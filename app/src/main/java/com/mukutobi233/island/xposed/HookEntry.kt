package com.mukutobi233.island.xposed

import android.app.Application
import com.mukutobi233.island.amap.AmapHook
import com.mukutobi233.island.sysui.SystemUiHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/**
 * `MukuIsland` 模块在各个被注入进程中的唯一入口（`META-INF/xposed/java_init.list`）。
 */
class HookEntry : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        Xp.attach(this)
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        Xp.attach(this)
        val pkg = param.packageName
        val cl = param.defaultClassLoader
        val process = runCatching { Application.getProcessName() }.getOrNull()

        when (pkg) {
            IpcContract.PKG_AMAP -> {
                // 跳过定位、推送等子进程，仅在主进程安装公交地铁通道与通知 Hook
                if (process != null && process != IpcContract.PKG_AMAP) return
                Xp.log("开始挂载高德主进程 Hook (process=${process ?: pkg})")
                AmapHook.install(cl)
            }

            IpcContract.PKG_SYSTEMUI -> {
                if (process != null && process != IpcContract.PKG_SYSTEMUI) return
                Xp.log("开始挂载 SystemUI Hook")
                SystemUiHook.install(cl)
            }
        }
    }
}
