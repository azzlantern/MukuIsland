package com.mukutobi233.island.amap

import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.mukutobi233.island.island.TransitIslandManager
import com.mukutobi233.island.xposed.IpcContract
import com.mukutobi233.island.xposed.Xp
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 高德地图（`com.autonavi.minimap`）主进程统一挂载入口。
 */
internal object AmapHook {
    private const val TAG = "AmapHook: "
    private val registered = AtomicBoolean(false)

    fun install(cl: ClassLoader) {
        hookApplicationLifecycle(cl)
        TransitIslandManager.installHooks()
        AmapOppoBridge.install(cl)
        AmapTransitShare.install(cl)
        tryRegisterExistingApp()
    }

    private fun hookApplicationLifecycle(cl: ClassLoader) {
        runCatching {
            val instr = Xp.findClass("android.app.Instrumentation", cl)
            Xp.hookAll("amap.app.create", instr, "callApplicationOnCreate") { chain ->
                val out = chain.proceed()
                val app = chain.args.firstOrNull() as? Application
                if (app != null && Application.getProcessName() == IpcContract.PKG_AMAP) {
                    registerInApp(app)
                }
                out
            }
        }.onFailure { t ->
            Xp.w("${TAG}挂载 Application 创建失败: $t")
        }
    }

    private fun tryRegisterExistingApp() {
        val app = runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Application
        }.getOrNull() ?: return
        if (Application.getProcessName() == IpcContract.PKG_AMAP) {
            registerInApp(app)
        }
    }

    private fun registerInApp(app: Application) {
        if (!registered.compareAndSet(false, true)) return
        AmapTransitShare.attachAppContext(app)

        IpcContract.registerGuarded(
            context = app,
            filter = IntentFilter(IpcContract.ACTION_AMAP_CMD),
            tag = TAG,
        ) {
            object : IpcContract.GuardedReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (!IpcContract.admit(this, intent)) return
                    val op = intent.getStringExtra("transit")
                    resultData = when {
                        op != null -> {
                            val json = intent.getStringExtra("json")
                                ?: intent.getStringExtra("why")
                                ?: ""
                            AmapTransitShare.handleCommand(op, json)
                        }
                        intent.getBooleanExtra("ledger", false) ->
                            AmapTransitShare.Ledger.dump()
                        intent.getBooleanExtra("events", false) ->
                            AmapTransitShare.Ledger.eventsDump()
                        intent.getBooleanExtra("tail", false) ->
                            Xp.tail(60)
                        else -> AmapTransitShare.describe() + "\n--- 最近日志 ---\n" + Xp.tail(20)
                    }
                }
            }
        }
        Xp.log("${TAG}高德主进程广播控制器注册完成")
    }
}
