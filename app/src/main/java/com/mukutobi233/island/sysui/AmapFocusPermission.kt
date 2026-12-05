package com.mukutobi233.island.sysui

import com.mukutobi233.island.xposed.IpcContract
import com.mukutobi233.island.xposed.Xp
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 监听 SystemUI 控制中心插件动态加载器，为高德及 MukuIsland 放行自定义焦点通知（`canCustomFocus` / `canPassXMSPermission`）。
 */
internal object AmapFocusPermission {
    private const val TAG = "FocusPerm: "
    private const val SETTINGS_MANAGER = "miui.systemui.notification.NotificationSettingsManager"
    private val ASKED_METHODS = arrayOf("canCustomFocus", "canPassXMSPermission")

    private val allowedPackages = setOf(IpcContract.PKG_AMAP, IpcContract.PKG_SELF)
    private val hooked = AtomicBoolean(false)
    private val watching = AtomicBoolean(false)
    private val loggedOnce = Collections.synchronizedSet(HashSet<String>())

    fun isHooked(): Boolean = hooked.get()

    fun install(cl: ClassLoader) {
        tryHookInLoader(cl, "systemui_cl")
        watchClassLoaders()
    }

    private fun watchClassLoaders() {
        if (!watching.compareAndSet(false, true)) return
        runCatching {
            val base = Class.forName("dalvik.system.BaseDexClassLoader")
            for (ctor in base.declaredConstructors) {
                ctor.isAccessible = true
                Xp.hook("sysui.focus.loader_watch", ctor) { chain ->
                    val out = chain.proceed()
                    if (!hooked.get() && chain.thisObject is ClassLoader) {
                        tryHookInLoader(chain.thisObject as ClassLoader, "plugin_loader")
                    }
                    out
                }
            }
            Xp.log("${TAG}已监听动态插件 ClassLoader")
        }.onFailure { t ->
            Xp.w("${TAG}监听 ClassLoader 失败: $t")
        }
    }

    private fun tryHookInLoader(cl: ClassLoader, source: String) {
        if (hooked.get()) return
        val cls = Xp.findClassOrNull(SETTINGS_MANAGER, cl) ?: return
        var count = 0
        for (methodName in ASKED_METHODS) {
            runCatching {
                Xp.hookAll("sysui.focus.$methodName", cls, methodName) { chain ->
                    val pkg = chain.args.firstOrNull() as? String
                    if (pkg != null && pkg in allowedPackages) {
                        if (loggedOnce.add("$methodName:$pkg")) {
                            Xp.log("${TAG}已放行 $methodName($pkg)")
                        }
                        return@hookAll java.lang.Boolean.TRUE
                    }
                    chain.proceed()
                }
                count++
            }.onFailure { t ->
                Xp.d("${TAG}$methodName 不存在: $t")
            }
        }
        if (count > 0 && hooked.compareAndSet(false, true)) {
            Xp.log("${TAG}已在 $source 中挂载 $count 项焦点权限 Hook")
        }
    }
}
