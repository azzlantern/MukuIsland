package com.mukutobi233.island.xposed

import android.content.SharedPreferences
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.mukutobi233.island.prefs.PrefsSchema
import com.mukutobi233.island.prefs.TransitConfig
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 基于 `libxposed` API 102 的极简 Hook 与日志工具。
 */
object Xp {
    private const val LOG_TAG = "MukuIsland-Xposed"
    private const val TAIL_LIMIT = 180

    @Volatile
    private var api: XposedInterface? = null

    @Volatile
    var config: TransitConfig = TransitConfig()
        private set

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val configListeners = CopyOnWriteArrayList<(TransitConfig) -> Unit>()
    private val logTail = ArrayDeque<String>(TAIL_LIMIT)

    // 强引用监听器，防止被 SharedPreferences 弱引用回收
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
        refreshConfig(prefs)
    }

    fun attach(xposed: XposedInterface) {
        if (api == null) {
            api = xposed
        }
        initRemotePrefs(xposed)
    }

    fun isAttached(): Boolean = api != null

    @Synchronized
    private fun initRemotePrefs(xposed: XposedInterface) {
        if (remotePrefs != null) return
        runCatching {
            val prefs = xposed.getRemotePreferences(PrefsSchema.GROUP_NAME)
            remotePrefs = prefs
            prefs.registerOnSharedPreferenceChangeListener(prefListener)
            config = PrefsSchema.readFrom(prefs)
            log("RemotePreferences 已挂载: enabled=${config.enabled}, landmark=${config.landmarkEnabled}")
        }.onFailure { t ->
            w("RemotePreferences 不可用，使用默认配置: $t")
        }
    }

    private fun refreshConfig(prefs: SharedPreferences) {
        runCatching {
            val next = PrefsSchema.readFrom(prefs)
            config = next
            for (listener in configListeners) {
                runCatching { listener(next) }
            }
        }.onFailure { t ->
            w("刷新配置失败: $t")
        }
    }

    fun addConfigListener(notifyNow: Boolean = false, listener: (TransitConfig) -> Unit) {
        configListeners.add(listener)
        if (notifyNow) listener(config)
    }

    fun mainHandler(): Handler = mainHandler

    fun newWorkerHandler(name: String): Handler {
        val thread = HandlerThread(name)
        thread.start()
        return Handler(thread.looper)
    }

    // ------------------------------------------------------------------ 日志

    fun log(msg: String) = write(Log.INFO, msg)

    fun d(msg: String) {
        if (!config.verboseLog) return
        write(Log.INFO, "[D] $msg")
    }

    fun w(msg: String) = write(Log.WARN, msg)

    private fun write(priority: Int, msg: String) {
        val line = "${SystemClock.uptimeMillis()} $msg"
        synchronized(logTail) {
            if (logTail.size >= TAIL_LIMIT) logTail.removeFirst()
            logTail.addLast(line)
        }
        val x = api
        if (x != null) {
            x.log(priority, LOG_TAG, msg)
        } else {
            Log.println(priority, LOG_TAG, msg)
        }
    }

    fun tail(maxLines: Int = 50, grep: String? = null): String {
        val hits = synchronized(logTail) {
            logTail.filter { grep == null || it.contains(grep) }
        }
        val start = (hits.size - maxLines.coerceAtLeast(1)).coerceAtLeast(0)
        return hits.subList(start, hits.size).joinToString("\n")
    }

    // ------------------------------------------------------------------ 反射与 Hook

    fun findClass(name: String, cl: ClassLoader): Class<*> =
        try {
            Class.forName(name, false, cl)
        } catch (e: ClassNotFoundException) {
            throw IllegalArgumentException("找不到类 $name", e)
        }

    fun findClassOrNull(name: String, cl: ClassLoader): Class<*>? =
        try {
            Class.forName(name, false, cl)
        } catch (_: Throwable) {
            null
        }

    fun hook(id: String, target: Executable, hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
        val x = api ?: throw IllegalStateException("XposedInterface 尚未初始化")
        return x.hook(target).setId(id).intercept(hooker)
    }

    fun hookAll(
        id: String,
        cls: Class<*>,
        methodName: String,
        hooker: XposedInterface.Hooker,
    ): List<XposedInterface.HookHandle> {
        val out = ArrayList<XposedInterface.HookHandle>()
        for (m in cls.declaredMethods) {
            if (m.name == methodName) {
                runCatching { m.isAccessible = true }
                out += hook("$id#${signature(m)}", m, hooker)
            }
        }
        if (out.isEmpty()) {
            throw IllegalArgumentException("找不到方法 ${cls.name}.$methodName")
        }
        return out
    }

    fun hookAllConstructors(
        id: String,
        cls: Class<*>,
        hooker: XposedInterface.Hooker,
    ): List<XposedInterface.HookHandle> {
        val out = ArrayList<XposedInterface.HookHandle>()
        for (c in cls.declaredConstructors) {
            runCatching { c.isAccessible = true }
            out += hook("$id#<init>(${signature(c)})", c, hooker)
        }
        return out
    }

    private fun signature(e: Executable): String =
        e.parameterTypes.joinToString(",") { it.simpleName }.ifEmpty { "()" }

    private fun findField(obj: Any, name: String): Field {
        var c: Class<*>? = obj.javaClass
        while (c != null) {
            try {
                val f = c.getDeclaredField(name)
                f.isAccessible = true
                return f
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        throw IllegalArgumentException("找不到字段 ${obj.javaClass.name}.$name")
    }

    fun getObjectField(obj: Any, name: String): Any? = findField(obj, name).get(obj)

    fun setObjectField(obj: Any, name: String, value: Any?) {
        findField(obj, name).set(obj, value)
    }
}
