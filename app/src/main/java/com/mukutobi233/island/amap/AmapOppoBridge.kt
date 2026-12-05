package com.mukutobi233.island.amap

import android.content.ContentProviderClient
import android.content.ContentResolver
import android.os.Bundle
import com.mukutobi233.island.xposed.Xp
import org.json.JSONObject
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 在 HyperOS 上伪装并激活高德内部 OPPO 智能卡片通道（`bizType 113`），
 * 使高德在规划导航后持续吐出行程规划（`type 24`）与实时站点数据（`type 25`）。
 */
internal object AmapOppoBridge {
    private const val TAG = "Bridge: "
    private const val AUTHORITY = "IntelligentIntent"
    private const val STAND_IN = "settings"
    private const val INTENT_NAME = "Navigation.NotifyPublicTransportStatus"
    private const val CODE_OK = 0
    private const val CODE_UNSUPPORTED = 1003

    private const val WEARABLE = "com.amap.bundle.wearable.ajx.NativesModuleWearable"
    private const val WEARABLE_SERVICE = "com.amap.bundle.wearable.WearableService"
    private val OPPO_CARDS = arrayOf(
        "com.amap.bundle.wearable.connect.template.oppo.intelligent.LiveCardOppoIntelligentTemplate",
        "il3",
    )
    private val BIZ_TABLES = arrayOf(
        "com.amap.bundle.wearable.connect.config.BizDeviceConfigManager",
        "xn0",
    )
    private const val BIZ_DEVICE_CONFIG = "com.amap.bundle.wearable.connect.config.BizDeviceConfig"

    private const val LIVE_BIZ = 113
    private const val OPPO_BIZ = 10200
    private const val OPPO_DEVICE = "thid_sdk_template_oppo_intelligent"
    private const val OPPO_BEGIN_DATA =
        """{"authority":"$AUTHORITY","intentName":"$INTENT_NAME"}"""

    private val standInClients: MutableSet<ContentProviderClient> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))
    private val bridging = AtomicBoolean(false)
    private val statusMap = LinkedHashMap<String, String>()

    @Volatile
    private var oppoCardClass: Class<*>? = null

    @Volatile
    private var configLookup: Method? = null

    @Volatile
    private var cachedOppoConfig: Any? = null

    private val acquireCount = AtomicInteger()
    private val shareCount = AtomicInteger()

    fun install(cl: ClassLoader) {
        installProviderHook()
        installOppoChannelHooks(cl)
    }

    private fun installProviderHook() {
        runCatching {
            for (name in arrayOf("acquireUnstableContentProviderClient", "acquireContentProviderClient")) {
                Xp.hookAll("amap.bridge.$name", ContentResolver::class.java, name) { chain ->
                    val out = chain.proceed()
                    val asked = chain.args.getOrNull(0) as? String
                    if (out != null || asked != AUTHORITY) return@hookAll out
                    acquireCount.incrementAndGet()
                    val client = (chain.thisObject as ContentResolver)
                        .acquireUnstableContentProviderClient(STAND_IN)
                        ?: run {
                            Xp.w("${TAG}无法获取替身 ContentProviderClient")
                            return@hookAll null
                        }
                    standInClients.add(client)
                    Xp.log("${TAG}已接管 $AUTHORITY 请求 (#${acquireCount.get()})")
                    client
                }
            }
            Xp.hookAll("amap.bridge.provider_call", ContentProviderClient::class.java, "call") { chain ->
                if (chain.thisObject !in standInClients) return@hookAll chain.proceed()
                val args = chain.args
                val offset = if (args.size >= 4) 1 else 0
                answerProviderCall(
                    method = args.getOrNull(offset) as? String,
                    arg = args.getOrNull(offset + 1) as? String,
                    extras = args.getOrNull(offset + 2) as? Bundle,
                )
            }
        }.onFailure { t ->
            Xp.w("${TAG}Provider 伪装安装失败: $t")
        }
    }

    private fun installOppoChannelHooks(cl: ClassLoader) {
        runCatching {
            val card = OPPO_CARDS.firstNotNullOfOrNull { Xp.findClassOrNull(it, cl) }
                ?: throw IllegalArgumentException("未找到 OPPO 卡片类")
            oppoCardClass = card
            hookOppoCard(card)
            Xp.log("${TAG}已挂载 OPPO 卡片类: ${card.name}")
        }.onFailure { t ->
            Xp.w("${TAG}OPPO 卡片类挂载失败: $t")
        }

        runCatching {
            val table = BIZ_TABLES.firstNotNullOfOrNull { Xp.findClassOrNull(it, cl) }
                ?: throw IllegalArgumentException("未找到 BizDeviceConfigManager")
            val lookup = findConfigLookup(table)
                ?: throw IllegalArgumentException("未找到配置查询方法 on ${table.name}")
            configLookup = lookup
            lookup.isAccessible = true
            Xp.hook("amap.bridge.biz_table", lookup) { chain ->
                val out = chain.proceed()
                val biz = chain.args.firstOrNull { it is Int } as? Int
                if (biz != null && biz != OPPO_BIZ && out is List<*>) {
                    injectOppoConfig(biz, out, cl)
                } else {
                    out
                }
            }
            Xp.log("${TAG}已挂载设备表: ${table.name}.${lookup.name}")
        }.onFailure { t ->
            Xp.w("${TAG}设备表挂载失败: $t")
        }

        // 兼容旧版本高德（`bizBegin` 仍显式携带 IWearableService 参数的场景）
        runCatching {
            val module = Xp.findClass(WEARABLE, cl)
            val legacyBegins = module.declaredMethods.filter {
                (it.name == "bizBegin" || it.name == "bizBeginWithData") &&
                    it.parameterTypes.firstOrNull() == Integer.TYPE
            }
            var legacyCount = 0
            for (begin in legacyBegins) {
                val iface = begin.parameterTypes.firstOrNull {
                    it.name.contains("earable") && it.isInterface
                } ?: continue
                begin.isAccessible = true
                Xp.hook("amap.bridge.legacy_${begin.name}", begin) { chain ->
                    val biz = chain.args.firstOrNull { it is Int } as? Int
                    val svc = chain.args.firstOrNull { iface.isInstance(it) }
                    if (biz != null && biz != OPPO_BIZ && svc != null) {
                        openLegacyOppoChannel(svc, biz)
                    }
                    chain.proceed()
                }
                legacyCount++
            }
            if (legacyCount > 0) {
                Xp.log("${TAG}已启用旧版兼容通道注入 ($legacyCount)")
            } else {
                Xp.log("${TAG}已启用新版直接注入模式 (bizType=$LIVE_BIZ)")
            }
        }.onFailure { t ->
            Xp.w("${TAG}兼容通道 Hook 检查异常: $t")
        }

        runCatching {
            val svc = Xp.findClass(WEARABLE_SERVICE, cl)
            Xp.hookAll("amap.bridge.biz_end", svc, "bizEnd") { chain ->
                if (bridging.get()) return@hookAll chain.proceed()
                val biz = chain.args.firstOrNull { it is Int } as? Int
                val shouldClose = synchronized(statusMap) {
                    biz != null && biz != OPPO_BIZ && statusMap.containsKey("bizBegin($biz)")
                }
                val target = chain.thisObject
                val out = chain.proceed()
                if (shouldClose && target != null) closeLegacyOppoChannel(target, biz!!)
                out
            }
        }
    }

    private fun hookOppoCard(card: Class<*>) {
        runCatching {
            Xp.hookAll("amap.bridge.card_support", card, "isSupport") { chain ->
                armOppoCard(chain.thisObject)
                chain.proceed()
            }
        }
        runCatching {
            Xp.hookAll("amap.bridge.card_connect", card, "connect") { chain ->
                setStatus("card", "connected")
                Xp.log("${TAG}$OPPO_DEVICE 已连接")
                chain.proceed()
            }
        }
        runCatching {
            Xp.hookAll("amap.bridge.card_disconnect", card, "disconnect") { chain ->
                setStatus("card", "disconnected")
                chain.proceed()
            }
        }
    }

    private fun armOppoCard(device: Any?) {
        if (device == null) return
        val invoked = runCatching {
            device.javaClass.getMethod("onReceiveBizBeginData", String::class.java)
                .invoke(device, OPPO_BEGIN_DATA)
            true
        }.getOrDefault(false)
        if (invoked) return

        runCatching {
            Xp.setObjectField(device, "h", AUTHORITY)
            Xp.setObjectField(device, "g", INTENT_NAME)
        }.onFailure { t ->
            Xp.d("${TAG}旧版卡片字段填充失败: $t")
        }
    }

    private fun answerProviderCall(method: String?, arg: String?, extras: Bundle?): Bundle {
        val result = try {
            when (method) {
                "queryFeature" -> {
                    val data = JSONObject()
                    when (arg) {
                        "querySupportIntent" ->
                            data.put(arg, extras?.getString("intentName") == INTENT_NAME)
                        "querySupportIntentByPackage" -> data.put(INTENT_NAME, true)
                        "enableIntelligentIntent" -> data.put(arg, true)
                        else -> return Bundle().apply {
                            putString("result", makeResult(CODE_UNSUPPORTED, null).toString())
                        }
                    }
                    makeResult(CODE_OK, data.toString())
                }

                "shareIntent" -> {
                    val data = extras?.getString("intentData")
                    if (data.isNullOrEmpty()) makeResult(CODE_UNSUPPORTED, null)
                    else {
                        shareCount.incrementAndGet()
                        makeResult(CODE_OK, null)
                    }
                }

                "deleteIntent", "deleteEntity", "getSid" -> makeResult(CODE_OK, null)
                else -> makeResult(CODE_UNSUPPORTED, null)
            }
        } catch (t: Throwable) {
            Xp.w("${TAG}Provider 调用失败 ($method): $t")
            makeResult(CODE_UNSUPPORTED, null)
        }
        return Bundle().apply { putString("result", result.toString()) }
    }

    private fun makeResult(code: Int, data: String?): JSONObject = JSONObject()
        .put("code", code)
        .put("message", if (code == CODE_OK) "success" else "unsupported")
        .apply { if (data != null) put("data", data) }

    private fun findConfigLookup(table: Class<*>): Method? =
        table.declaredMethods.firstOrNull { m ->
            Modifier.isStatic(m.modifiers) &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Integer.TYPE &&
                m.parameterTypes[1] == String::class.java &&
                List::class.java.isAssignableFrom(m.returnType)
        } ?: table.declaredMethods.firstOrNull { m ->
            m.name == "a" && m.parameterTypes.size == 2 && m.parameterTypes[0] == Integer.TYPE
        }

    private fun injectOppoConfig(biz: Int, list: List<*>, cl: ClassLoader): List<*> {
        val legacyKey = "bizBegin($biz)"
        val active = biz == LIVE_BIZ || synchronized(statusMap) { statusMap.containsKey(legacyKey) }
        if (!active) return list

        val statusKey = if (biz == LIVE_BIZ) "biz($biz)" else legacyKey
        return try {
            val cfg = cachedOppoConfig ?: resolveOppoConfig(cl).also { cachedOppoConfig = it }
            if (cfg == null) {
                setStatus(statusKey, "no_10200_cfg")
                return list
            }
            val exists = list.any { it === cfg || it == cfg || it?.toString()?.contains(OPPO_DEVICE) == true }
            if (exists) return list

            val copy = ArrayList<Any?>(list.size + 1)
            copy.addAll(list)
            copy.add(cfg)
            setStatus(statusKey, "injected(${copy.size})")
            copy
        } catch (t: Throwable) {
            setStatus(statusKey, "err:$t")
            list
        }
    }

    private fun resolveOppoConfig(cl: ClassLoader): Any? {
        configLookup?.let { lookup ->
            runCatching {
                val out = lookup.invoke(null, OPPO_BIZ, null) as? List<*>
                if (!out.isNullOrEmpty()) return out[0]
            }
        }
        return runCatching {
            Xp.findClass(BIZ_DEVICE_CONFIG, cl)
                .getConstructor(String::class.java)
                .newInstance(OPPO_DEVICE)
        }.getOrNull()
    }

    private fun openLegacyOppoChannel(svc: Any, biz: Int) {
        val key = "bizBegin($biz)"
        synchronized(statusMap) {
            if (statusMap.containsKey(key)) return
            statusMap[key] = "opening"
        }
        if (!bridging.compareAndSet(false, true)) return
        try {
            val methodWithData = serviceMethod(svc, "bizBeginWithData")
            val methodPlain = serviceMethod(svc, "bizBegin")
            val cbType = (methodWithData ?: methodPlain)?.parameterTypes?.get(1) ?: return
            val cb = Proxy.newProxyInstance(cbType.classLoader, arrayOf(cbType)) { self, m, args ->
                when (m.name) {
                    "hashCode" -> System.identityHashCode(self)
                    "equals" -> self === args?.firstOrNull()
                    "toString" -> "MukuIsland-OppoBridge-Callback"
                    "callback" -> {
                        setStatus(key, "callback:${args?.firstOrNull()}")
                        null
                    }
                    else -> null
                }
            }
            if (methodWithData != null) {
                methodWithData.invoke(svc, OPPO_BIZ, OPPO_BEGIN_DATA, cb, null)
            } else if (methodPlain != null) {
                methodPlain.invoke(svc, OPPO_BIZ, cb, null)
                serviceMethod(svc, "bizBeginWithData")?.invoke(svc, OPPO_BIZ, OPPO_BEGIN_DATA, cb, null)
            }
        } catch (t: Throwable) {
            setStatus(key, "failed:$t")
        } finally {
            bridging.set(false)
        }
    }

    private fun closeLegacyOppoChannel(svc: Any, biz: Int) {
        if (!bridging.compareAndSet(false, true)) return
        try {
            serviceMethod(svc, "bizEnd")?.invoke(svc, OPPO_BIZ)
            synchronized(statusMap) { statusMap.remove("bizBegin($biz)") }
        } catch (t: Throwable) {
            Xp.d("${TAG}关闭兼容通道失败: $t")
        } finally {
            bridging.set(false)
        }
    }

    private fun serviceMethod(svc: Any, name: String): Method? =
        svc.javaClass.methods.firstOrNull {
            it.name == name && it.parameterTypes.firstOrNull() == Integer.TYPE
        }

    private fun setStatus(key: String, value: String) {
        synchronized(statusMap) { statusMap[key] = value }
    }

    fun describe(): String = synchronized(statusMap) {
        "bridge(acquires=${acquireCount.get()}, shares=${shareCount.get()}, " +
            "${if (statusMap.isEmpty()) "idle" else statusMap.entries.joinToString { "${it.key}=${it.value}" }})"
    }
}
