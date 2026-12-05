package com.mukutobi233.island.sysui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.ShizukuProvider
import rikka.shizuku.ShizukuRemoteProcess
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 小米 HyperOS 焦点通知（超级岛）权限探测与 Shizuku 云控绕过辅助工具。
 *
 * HyperOS 焦点通知的首道白名单由 `com.xiaomi.xmsf` 向云端发起校验。免 Root + Shizuku 模式下，
 * 在发送官方标准超级岛通知前短暂阻断 `com.xiaomi.xmsf` 联网并在下发后自动恢复，可使云控查询失效从而
 * 放行标准超级岛通道；同时提供一键手动恢复兜底入口，防止 MiPush 等系统服务长期受限。
 */
internal object FocusPermissionHelper {

    private const val FOCUS_PROVIDER_URI = "content://miui.statusbar.notification.public"
    private const val SHIZUKU_MANAGER_PKG = ShizukuProvider.MANAGER_APPLICATION_ID
    private const val XMSF_PACKAGE = "com.xiaomi.xmsf"
    private const val FIREWALL_CHAIN_OEM_DENY = 9
    private const val RULE_ALLOW = 0
    private const val RULE_DENY = 2
    private const val BYPASS_SETTLE_MS = 180L
    private const val AUTO_RESTORE_DELAY_MS = 1500L

    private val UID_REGEX = Regex("uid:(\\d+)")

    private val newProcessMethod: Method? by lazy {
        runCatching {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    private val bypassLock = Any()
    private val bypassExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "muku-xmsf-bypass").apply { isDaemon = true }
    }
    private val bypassSeq = AtomicLong(0L)
    private var pendingRestoreFuture: ScheduledFuture<*>? = null

    @Volatile
    private var xmsfRestrictedByUs: Boolean = false

    @Volatile
    var lastXmsfStatus: String = ""
        private set

    data class FocusPermissionState(
        val focusProtocol: Int,
        val canShowFocus: Boolean,
        val canCustomFocus: Boolean?,
        val postNotificationsGranted: Boolean,
        val shizukuInstalled: Boolean,
        val shizukuRunning: Boolean,
        val shizukuGranted: Boolean,
    ) {
        val shizukuReady: Boolean
            get() = shizukuRunning && shizukuGranted
    }

    data class GrantResult(
        val granted: Boolean,
        val message: String,
        val state: FocusPermissionState,
        val detail: String = "",
    )

    data class XmsfNetworkResult(
        val ok: Boolean,
        val enabled: Boolean,
        val method: String,
        val message: String,
        val uid: Int = -1,
    )

    fun focusProtocolVersion(context: Context): Int =
        runCatching {
            Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
        }.getOrDefault(0)

    /**
     * 通过小米官方接口 `content://miui.statusbar.notification.public` 查询 `canShowFocus(package)`。
     */
    fun canShowFocus(context: Context): Boolean =
        runCatching {
            val args = Bundle().apply { putString("package", context.packageName) }
            val ret = context.contentResolver.call(
                Uri.parse(FOCUS_PROVIDER_URI),
                "canShowFocus",
                null,
                args,
            )
            ret?.getBoolean("canShowFocus", false) ?: false
        }.getOrDefault(false)

    /**
     * 查询 SystemUI 是否对本包开放自定义焦点布局（`canCustomFocus`）。
     * 异常或接口不存在时返回 `null`。
     */
    fun canCustomFocus(context: Context): Boolean? =
        runCatching {
            val args = Bundle().apply { putString("package", context.packageName) }
            val ret = context.contentResolver.call(
                Uri.parse(FOCUS_PROVIDER_URI),
                "canCustomFocus",
                null,
                args,
            ) ?: return null
            if (ret.containsKey("canCustomFocus")) {
                ret.getBoolean("canCustomFocus", false)
            } else {
                null
            }
        }.getOrNull()

    fun hasPostNotificationsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

    fun isShizukuInstalled(context: Context): Boolean =
        runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_MANAGER_PKG, 0)
            true
        }.getOrDefault(false)

    fun isShizukuRunning(): Boolean =
        runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun isShizukuAuthorized(): Boolean =
        isShizukuRunning() &&
            runCatching {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)

    fun inspect(context: Context): FocusPermissionState = FocusPermissionState(
        focusProtocol = focusProtocolVersion(context),
        canShowFocus = canShowFocus(context),
        canCustomFocus = canCustomFocus(context),
        postNotificationsGranted = hasPostNotificationsPermission(context),
        shizukuInstalled = isShizukuInstalled(context),
        shizukuRunning = isShizukuRunning(),
        shizukuGranted = isShizukuAuthorized(),
    )

    fun requestShizukuPermission(requestCode: Int): Boolean {
        if (!isShizukuRunning()) return false
        return runCatching {
            Shizuku.requestPermission(requestCode)
            true
        }.getOrDefault(false)
    }

    fun openShizukuApp(context: Context): Boolean =
        runCatching {
            val pm = context.packageManager
            val intent = pm.getLaunchIntentForPackage(SHIZUKU_MANAGER_PKG)
                ?: Intent("moe.shizuku.manager.MANAGE_APPLICATIONS").setPackage(SHIZUKU_MANAGER_PKG)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)

    fun addPermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.addRequestPermissionResultListener(listener) }
    }

    fun removePermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
    }

    /**
     * 解析小米服务框架（`com.xiaomi.xmsf`）的内核 UID。
     */
    fun resolveXmsfUid(context: Context): Int {
        val fromPm = runCatching {
            context.packageManager.getPackageUid(XMSF_PACKAGE, 0)
        }.getOrDefault(-1)
        if (fromPm > 0) return fromPm

        if (isShizukuAuthorized()) {
            val out = runShell("pm list packages -U $XMSF_PACKAGE", "resolve xmsf uid")
            val match = UID_REGEX.find(out)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (match != null && match > 0) return match
        }
        return -1
    }

    /**
     * 通过 Shizuku 临时阻断或恢复 `com.xiaomi.xmsf` 联网状态。
     * 按优先级依次探测 Connectivity/NetworkManagement Binder、`cmd connectivity` 与 `cmd netpolicy` Shell 接口，
     * 全程捕获异常绝不崩溃。
     */
    fun setXmsfNetworkingEnabled(context: Context, enabled: Boolean): XmsfNetworkResult {
        if (!isShizukuAuthorized()) {
            val msg = if (!isShizukuRunning()) {
                "Shizuku 服务未运行，无法控制 $XMSF_PACKAGE 联网"
            } else {
                "Shizuku 尚未授权，无法控制 $XMSF_PACKAGE 联网"
            }
            lastXmsfStatus = msg
            return XmsfNetworkResult(ok = false, enabled = enabled, method = "none", message = msg)
        }

        val appCtx = context.applicationContext ?: context
        val uid = resolveXmsfUid(appCtx)
        val failures = ArrayList<String>()

        // 1. 优先尝试 Connectivity / NetworkManagement 系统服务 Binder（无子进程开销）
        if (uid > 0) {
            val binderResult = tryConnectivityBinder(uid, enabled, failures)
            if (binderResult != null) {
                if (enabled) xmsfRestrictedByUs = false
                lastXmsfStatus = binderResult.message
                return binderResult
            }
        } else {
            failures += "未能解析 $XMSF_PACKAGE UID"
        }

        // 2. 次级探测 `cmd connectivity set-package-networking-enabled`
        val connectivityShell = tryConnectivityCommand(enabled, failures)
        if (connectivityShell != null) {
            if (enabled) xmsfRestrictedByUs = false
            lastXmsfStatus = connectivityShell.message
            return connectivityShell
        }

        // 3. 兜底探测 `cmd netpolicy` 后台网络黑名单
        if (uid > 0) {
            val netpolicyShell = tryNetpolicyCommand(uid, enabled, failures)
            if (netpolicyShell != null) {
                if (enabled) xmsfRestrictedByUs = false
                lastXmsfStatus = netpolicyShell.message
                return netpolicyShell
            }
        }

        val summary = failures.joinToString("；").ifEmpty { "当前系统版本限制网络策略接口" }
        val actionWord = if (enabled) "恢复" else "阻断"
        val msg = "${actionWord} $XMSF_PACKAGE 联网失败：$summary"
        lastXmsfStatus = msg
        return XmsfNetworkResult(ok = false, enabled = enabled, method = "none", message = msg, uid = uid)
    }

    /**
     * 一键恢复 `com.xiaomi.xmsf` 联网的手动兜底入口。
     * 同时清理所有未触发的延时恢复任务，确保 `cmd connectivity` 与 `cmd netpolicy` 均无残留限制。
     */
    fun restoreXmsfNetworking(context: Context): XmsfNetworkResult {
        val appCtx = context.applicationContext ?: context
        synchronized(bypassLock) {
            bypassSeq.incrementAndGet()
            pendingRestoreFuture?.cancel(false)
            pendingRestoreFuture = null
        }

        val primary = setXmsfNetworkingEnabled(appCtx, true)
        if (isShizukuAuthorized()) {
            val uid = primary.uid.takeIf { it > 0 } ?: resolveXmsfUid(appCtx)
            // 若主通道非 cmd connectivity / netpolicy，额外顺手清除潜在旧规则保证彻底恢复
            if (primary.method.startsWith("binder:")) {
                runShell("cmd connectivity set-package-networking-enabled true $XMSF_PACKAGE", "ensure connectivity restore")
            }
            if (uid > 0 && !primary.method.startsWith("cmd_netpolicy")) {
                runShell("cmd netpolicy remove restrict-background-blacklist $uid", "ensure netpolicy restore")
            }
        }
        xmsfRestrictedByUs = false
        return if (primary.ok) {
            primary.copy(message = "已恢复 $XMSF_PACKAGE 联网（${primary.method}）").also {
                lastXmsfStatus = it.message
            }
        } else {
            primary
        }
    }

    /**
     * 在 `com.xiaomi.xmsf` 临时断网窗口内异步执行通知发布（不阻塞主线程），并在发布完成后自动延时恢复联网。
     */
    fun runWithXmsfBypassAsync(context: Context, postBlock: () -> Unit) {
        val appCtx = context.applicationContext ?: context
        if (!isShizukuAuthorized()) {
            runCatching(postBlock)
            return
        }

        val token = bypassSeq.incrementAndGet()
        synchronized(bypassLock) {
            pendingRestoreFuture?.cancel(false)
            pendingRestoreFuture = null
        }

        runCatching {
            bypassExecutor.execute {
                var blockedHere = false
                try {
                    if (!xmsfRestrictedByUs) {
                        val res = setXmsfNetworkingEnabled(appCtx, false)
                        if (res.ok) {
                            xmsfRestrictedByUs = true
                            blockedHere = true
                            runCatching { Thread.sleep(BYPASS_SETTLE_MS) }
                        }
                    }
                    postBlock()
                } catch (_: Throwable) {
                    // 发送期间若异常，立刻尝试同步恢复避免残留断网
                    if (blockedHere || xmsfRestrictedByUs) {
                        runCatching { setXmsfNetworkingEnabled(appCtx, true) }
                        xmsfRestrictedByUs = false
                    }
                } finally {
                    if (xmsfRestrictedByUs) {
                        scheduleAutoRestore(appCtx, token)
                    }
                }
            }
        }.onFailure {
            runCatching(postBlock)
        }
    }

    /**
     * 取消超级岛通知时调用，若当前仍处于本工具触发的临时断网窗口，则安排恢复 `com.xiaomi.xmsf` 联网。
     */
    fun ensureXmsfRestoredOnCancel(context: Context) {
        if (!xmsfRestrictedByUs || !isShizukuAuthorized()) return
        val appCtx = context.applicationContext ?: context
        val token = bypassSeq.incrementAndGet()
        synchronized(bypassLock) {
            pendingRestoreFuture?.cancel(false)
            pendingRestoreFuture = null
        }
        runCatching {
            bypassExecutor.execute {
                if (bypassSeq.get() == token && xmsfRestrictedByUs) {
                    setXmsfNetworkingEnabled(appCtx, true)
                    xmsfRestrictedByUs = false
                }
            }
        }
    }

    private fun scheduleAutoRestore(appCtx: Context, token: Long) {
        synchronized(bypassLock) {
            pendingRestoreFuture?.cancel(false)
            pendingRestoreFuture = runCatching {
                bypassExecutor.schedule(
                    {
                        if (bypassSeq.get() == token && xmsfRestrictedByUs) {
                            runCatching { setXmsfNetworkingEnabled(appCtx, true) }
                            xmsfRestrictedByUs = false
                        }
                    },
                    AUTO_RESTORE_DELAY_MS,
                    TimeUnit.MILLISECONDS,
                )
            }.getOrNull()
        }
    }

    /**
     * 通过 Shizuku 执行通知授权并探测 `com.xiaomi.xmsf` 云控绕过能力；
     * 若未安装、未启动或当前系统限制 Shell/Binder 策略，安全捕获并返回清晰状态说明，绝不崩溃。
     */
    fun grantFocusWhitelistViaShizuku(
        context: Context,
        requestCode: Int = 1004,
    ): GrantResult {
        val current = inspect(context)
        if (!current.shizukuInstalled) {
            return GrantResult(
                granted = current.canShowFocus,
                message = "未检测到 Shizuku，请先安装并启动 Shizuku 服务",
                state = current,
            )
        }
        if (!current.shizukuRunning) {
            return GrantResult(
                granted = current.canShowFocus,
                message = "Shizuku 服务未启动，请先打开 Shizuku 并激活服务",
                state = current,
            )
        }
        if (!current.shizukuGranted) {
            val requested = requestShizukuPermission(requestCode)
            return GrantResult(
                granted = current.canShowFocus,
                message = if (requested) {
                    "已在系统弹窗中请求 Shizuku 授权，请点击允许后自动继续检测"
                } else {
                    "请先在 Shizuku 中授权 MukuIsland 访问"
                },
                state = current,
            )
        }

        val pkg = context.packageName
        val notes = ArrayList<String>()

        if (!current.postNotificationsGranted) {
            notes += runShell("pm grant $pkg ${Manifest.permission.POST_NOTIFICATIONS}", "grant POST_NOTIFICATIONS")
        }
        notes += runShell("cmd appops set $pkg POST_NOTIFICATION allow", "appops POST_NOTIFICATION")

        // 实测一次性短促阻断 + 立即恢复 com.xiaomi.xmsf 联网，验证当前 ROM 是否放行免 Root 云控绕过通道
        var bypassProbeOk = false
        var bypassMethod = ""
        val disableRes = setXmsfNetworkingEnabled(context, false)
        try {
            if (disableRes.ok) {
                bypassProbeOk = true
                bypassMethod = disableRes.method
                notes += "xmsf_bypass=${disableRes.method}"
            } else {
                notes += disableRes.message
            }
        } finally {
            val restoreRes = setXmsfNetworkingEnabled(context, true)
            if (disableRes.ok && !restoreRes.ok) {
                notes += "restore_warn=${restoreRes.message}"
            }
        }

        val after = inspect(context)
        val detail = notes.filter { it.isNotBlank() }.joinToString("；")
        val ok = after.canShowFocus || bypassProbeOk
        val msg = when {
            after.canShowFocus ->
                "系统焦点权限已放行（canShowFocus=true），免 Root 标准超级岛可用"
            bypassProbeOk ->
                "Shizuku 云控绕过通道就绪（$bypassMethod）：发送标准超级岛时将自动短暂阻断 $XMSF_PACKAGE 云控并立即恢复联网"
            else ->
                "Shizuku 权限已就绪，但当前系统限制了对 $XMSF_PACKAGE 联网规则控制，可能无法绕过云控白名单（详见明细）"
        }
        return GrantResult(
            granted = ok,
            message = msg,
            state = after,
            detail = detail,
        )
    }

    private fun tryConnectivityBinder(
        uid: Int,
        enabled: Boolean,
        failures: MutableList<String>,
    ): XmsfNetworkResult? {
        val rule = if (enabled) RULE_ALLOW else RULE_DENY
        val chains = arrayOf<Any>(FIREWALL_CHAIN_OEM_DENY, "oem_deny")
        val backends = listOf(
            "connectivity" to "android.net.IConnectivityManager\$Stub",
            "network_management" to "android.os.INetworkManagementService\$Stub",
        )

        for ((serviceName, stubClassName) in backends) {
            try {
                val binder = SystemServiceHelper.getSystemService(serviceName)
                if (binder == null) {
                    failures += "$serviceName binder 为空"
                    continue
                }
                val stubClass = Class.forName(stubClassName)
                val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
                val proxy = asInterface.invoke(null, ShizukuBinderWrapper(binder))
                if (proxy == null) {
                    failures += "$serviceName 代理为空"
                    continue
                }
                for (chain in chains) {
                    val stepError = runCatching {
                        if (!enabled) {
                            invokeResilient(proxy, arrayOf("setFirewallChainEnabled"), chain, true)
                        }
                        invokeResilient(
                            proxy,
                            arrayOf("setUidFirewallRule", "setFirewallUidRule"),
                            chain,
                            uid,
                            rule,
                        )
                    }.exceptionOrNull()
                    if (stepError == null) {
                        val action = if (enabled) "恢复" else "临时阻断"
                        return XmsfNetworkResult(
                            ok = true,
                            enabled = enabled,
                            method = "binder:$serviceName/$chain",
                            message = "已${action} $XMSF_PACKAGE 联网（binder:$serviceName/$chain）",
                            uid = uid,
                        )
                    } else {
                        failures += "$serviceName($chain): ${stepError.javaClass.simpleName}"
                    }
                }
            } catch (t: Throwable) {
                failures += "$serviceName: ${t.javaClass.simpleName}"
            }
        }
        return null
    }

    private fun tryConnectivityCommand(
        enabled: Boolean,
        failures: MutableList<String>,
    ): XmsfNetworkResult? {
        if (!enabled) {
            val chainOut = runShell("cmd connectivity set-chain3-enabled true", "enable chain3")
            if (chainOut.startsWith("err:") || chainOut.startsWith("fail(")) {
                failures += "chain3:$chainOut"
            }
        }
        val pkgOut = runShell(
            "cmd connectivity set-package-networking-enabled $enabled $XMSF_PACKAGE",
            "connectivity pkg=$enabled",
        )
        if (pkgOut.startsWith("ok:")) {
            val action = if (enabled) "恢复" else "临时阻断"
            return XmsfNetworkResult(
                ok = true,
                enabled = enabled,
                method = "cmd_connectivity",
                message = "已${action} $XMSF_PACKAGE 联网（cmd connectivity）",
            )
        }
        failures += "cmd connectivity: $pkgOut"
        return null
    }

    private fun tryNetpolicyCommand(
        uid: Int,
        enabled: Boolean,
        failures: MutableList<String>,
    ): XmsfNetworkResult? {
        val op = if (enabled) "remove" else "add"
        val out = runShell(
            "cmd netpolicy $op restrict-background-blacklist $uid",
            "netpolicy $op",
        )
        if (out.startsWith("ok:")) {
            val action = if (enabled) "恢复" else "限制"
            return XmsfNetworkResult(
                ok = true,
                enabled = enabled,
                method = "cmd_netpolicy",
                message = "已${action} $XMSF_PACKAGE 网络策略（cmd netpolicy）",
                uid = uid,
            )
        }
        failures += "cmd netpolicy: $out"
        return null
    }

    private fun invokeResilient(target: Any, methodNames: Array<String>, vararg args: Any) {
        for (name in methodNames) {
            for (method in target.javaClass.methods) {
                if (method.name != name || method.parameterCount != args.size) continue
                val adapted = adaptArgs(method.parameterTypes, args) ?: continue
                method.isAccessible = true
                try {
                    method.invoke(target, *adapted)
                    return
                } catch (e: InvocationTargetException) {
                    throw e.targetException ?: e
                }
            }
        }
        throw NoSuchMethodException("未找到匹配签名: ${methodNames.joinToString()}")
    }

    private fun adaptArgs(paramTypes: Array<Class<*>>, args: Array<out Any>): Array<Any?>? {
        val out = arrayOfNulls<Any>(args.size)
        for (i in args.indices) {
            val pt = paramTypes[i]
            val arg = args[i]
            when {
                pt == Int::class.javaPrimitiveType || pt == Int::class.javaObjectType -> {
                    out[i] = when (arg) {
                        is Number -> arg.toInt()
                        is Boolean -> if (arg) 1 else 0
                        else -> return null
                    }
                }
                pt == Boolean::class.javaPrimitiveType || pt == Boolean::class.javaObjectType -> {
                    out[i] = when (arg) {
                        is Boolean -> arg
                        is Number -> arg.toInt() != 0
                        else -> return null
                    }
                }
                pt == String::class.java && arg is String -> {
                    out[i] = arg
                }
                pt.isInstance(arg) -> {
                    out[i] = arg
                }
                else -> return null
            }
        }
        return out
    }

    private fun runShell(cmd: String, label: String): String {
        val method = newProcessMethod ?: return "err:$label(newProcess 不可用)"
        return runCatching {
            val proc = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? ShizukuRemoteProcess
                ?: return "err:$label(进程返回空)"
            val stdout = proc.inputStream.bufferedReader().use { it.readText() }.trim()
            val stderr = proc.errorStream.bufferedReader().use { it.readText() }.trim()
            val code = proc.waitFor()
            if (code == 0) {
                "ok:$stdout"
            } else {
                "fail($code):$label ${stderr.ifEmpty { stdout }}".trim()
            }
        }.getOrElse { t ->
            "err:$label(${t.javaClass.simpleName}: ${t.message})"
        }
    }
}
