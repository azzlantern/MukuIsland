package com.mukutobi233.island.sysui

import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.mukutobi233.island.xposed.IpcContract
import com.mukutobi233.island.xposed.Xp
import java.util.concurrent.atomic.AtomicBoolean

/**
 * `com.android.systemui` 统一注入入口：
 * 1. 放行高德 & MukuIsland 焦点通知与自定义布局权限；
 * 2. 监听小米智能卡出站扣费通知；
 * 3. 暴露状态查询广播供设置页/调试页确认激活态。
 */
internal object SystemUiHook {
    private const val TAG = "SysUiHook: "
    private val registered = AtomicBoolean(false)

    fun install(cl: ClassLoader) {
        AmapFocusPermission.install(cl)
        NfcExitMonitor.install(cl)
        hookApplicationLifecycle(cl)
        tryRegisterExistingApp()
    }

    private fun hookApplicationLifecycle(cl: ClassLoader) {
        runCatching {
            val instr = Xp.findClass("android.app.Instrumentation", cl)
            Xp.hookAll("sysui.app.create", instr, "callApplicationOnCreate") { chain ->
                val out = chain.proceed()
                (chain.args.firstOrNull() as? Application)?.let { registerInSystemUi(it) }
                out
            }
        }.onFailure { t ->
            Xp.w("${TAG}挂载 SystemUI Application 失败: $t")
        }
    }

    private fun tryRegisterExistingApp() {
        val app = runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Application
        }.getOrNull() ?: return
        registerInSystemUi(app)
    }

    private fun registerInSystemUi(app: Application) {
        if (!registered.compareAndSet(false, true)) return
        NfcExitMonitor.attachContext(app)

        IpcContract.registerGuarded(
            context = app,
            filter = IntentFilter(IpcContract.ACTION_SYSUI_CMD),
            tag = TAG,
        ) {
            object : IpcContract.GuardedReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (!IpcContract.admit(this, intent)) return
                    resultData = buildString {
                        append("sysui: focusHook=").append(AmapFocusPermission.isHooked())
                        append(" nfcHook=").append(NfcExitMonitor.isHooked())
                        append(" lastNfcFare=").append(NfcExitMonitor.lastFare().ifEmpty { "-" })
                        if (intent.getBooleanExtra("tail", false)) {
                            append("\n--- SystemUI 最近日志 ---\n").append(Xp.tail(40))
                        }
                    }
                }
            }
        }
        Xp.log("${TAG}SystemUI 广播控制器注册完成")
    }
}
