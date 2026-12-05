package com.mukutobi233.island.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import com.mukutobi233.island.BuildConfig
import com.mukutobi233.island.prefs.PrefsSchema
import com.mukutobi233.island.prefs.TransitConfig
import com.mukutobi233.island.xposed.IpcContract
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * `MukuIsland` 设置端与 LSPosed Service / 宿主进程的通信桥梁。
 */
object LsposedBridge {
    private const val LAUNCHER_ALIAS = "${BuildConfig.APPLICATION_ID}.LauncherAlias"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var initialized = false

    @Volatile
    private var amapHookObserved = false

    @Volatile
    private var systemUiHookObserved = false

    @Volatile
    private var systemUiFocusHookObserved = false

    private val _service = MutableStateFlow<XposedService?>(null)
    val service: StateFlow<XposedService?> = _service.asStateFlow()

    private val _config = MutableStateFlow(TransitConfig())
    val config: StateFlow<TransitConfig> = _config.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val app = context.applicationContext
        val local = app.getSharedPreferences(PrefsSchema.LOCAL_PREFS, Context.MODE_PRIVATE)
        _config.value = PrefsSchema.readFrom(local)

        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                _service.value = service
                pushToRemote(service, _config.value)
            }

            override fun onServiceDied(service: XposedService) {
                if (_service.value === service) _service.value = null
            }
        })
    }

    fun updateConfig(context: Context, transform: (TransitConfig) -> TransitConfig) {
        val raw = transform(_config.value)
        // 免 Root（未激活 LSPosed）下禁止隐藏桌面图标，防止用户误触失联
        val next = if (raw.hideLauncherIcon && !isAnyLspActive()) {
            raw.copy(hideLauncherIcon = false)
        } else {
            raw
        }
        _config.value = next
        val app = context.applicationContext
        app.getSharedPreferences(PrefsSchema.LOCAL_PREFS, Context.MODE_PRIVATE).edit {
            next.writeTo(this)
        }
        _service.value?.let { pushToRemote(it, next) }
        syncLauncherAlias(app, next.hideLauncherIcon)
    }

    private fun pushToRemote(svc: XposedService, cfg: TransitConfig) {
        runCatching {
            svc.getRemotePreferences(PrefsSchema.GROUP_NAME).edit().apply {
                cfg.writeTo(this)
                apply()
            }
        }
    }

    private fun syncLauncherAlias(context: Context, hide: Boolean) {
        runCatching {
            val state = if (hide) {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, LAUNCHER_ALIAS),
                state,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    fun isAmapHookKnownActive(): Boolean = _service.value != null || amapHookObserved

    fun isAnyLspActive(): Boolean = _service.value != null || amapHookObserved || systemUiHookObserved

    fun isSystemUiFocusHookActive(): Boolean = systemUiFocusHookObserved

    suspend fun queryAmap(context: Context, extraAction: ((Intent) -> Unit)? = null): String? {
        val reply = sendOrderedQuery(
            context = context,
            intent = Intent(IpcContract.ACTION_AMAP_CMD)
                .setPackage(IpcContract.PKG_AMAP)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .apply { extraAction?.invoke(this) },
        )
        amapHookObserved = reply != null
        return reply
    }

    suspend fun querySystemUi(context: Context, withTail: Boolean = false): String? {
        val reply = sendOrderedQuery(
            context = context,
            intent = Intent(IpcContract.ACTION_SYSUI_CMD)
                .setPackage(IpcContract.PKG_SYSTEMUI)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("tail", withTail),
        )
        systemUiHookObserved = reply != null
        systemUiFocusHookObserved = reply?.contains("focusHook=true") == true
        return reply
    }

    private suspend fun sendOrderedQuery(context: Context, intent: Intent): String? =
        suspendCancellableCoroutine { cont ->
            val app = context.applicationContext
            var finished = false
            val timeout = Runnable {
                if (!finished) {
                    finished = true
                    if (cont.isActive) cont.resume(null)
                }
            }
            mainHandler.postDelayed(timeout, 1200L)
            runCatching {
                app.sendOrderedBroadcast(
                    intent,
                    null,
                    IpcContract.shareIdentityOptions(),
                    object : BroadcastReceiver() {
                        override fun onReceive(c: Context?, i: Intent?) {
                            if (finished) return
                            finished = true
                            mainHandler.removeCallbacks(timeout)
                            if (cont.isActive) cont.resume(resultData)
                        }
                    },
                    mainHandler,
                    Activity.RESULT_OK,
                    null,
                    null,
                )
            }.onFailure {
                if (!finished) {
                    finished = true
                    mainHandler.removeCallbacks(timeout)
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
}
