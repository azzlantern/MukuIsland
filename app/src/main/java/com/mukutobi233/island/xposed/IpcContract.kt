package com.mukutobi233.island.xposed

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import com.mukutobi233.island.BuildConfig

/**
 * 受控的跨进程广播守卫（高德 / SystemUI / MukuIsland 设置端三方互通，并保留 adb DUMP 调试通路）。
 */
object IpcContract {
    const val PKG_SYSTEMUI = "com.android.systemui"
    const val PKG_AMAP = "com.autonavi.minimap"
    const val PKG_SELF = BuildConfig.APPLICATION_ID

    const val ACTION_AMAP_CMD = "com.mukutobi233.island.AMAP_CMD"
    const val ACTION_SYSUI_CMD = "com.mukutobi233.island.SYSUI_CMD"

    private const val PERM_DUMP = "android.permission.DUMP"
    private const val SHELL_UID = 2000
    private const val REFUSED_LOG_COOLDOWN_MS = 10_000L

    @Volatile
    private var lastRefusedAt = 0L

    private val trustedPackages = setOf(PKG_SYSTEMUI, PKG_AMAP, PKG_SELF)

    fun shareIdentityOptions(): Bundle =
        BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()

    fun send(context: Context, intent: Intent) {
        context.sendBroadcast(intent, null, shareIdentityOptions())
    }

    abstract class GuardedReceiver : BroadcastReceiver() {
        internal var viaDumpPermission: Boolean = false
        internal var logTag: String = ""
    }

    /**
     * 双重注册同一个接收器逻辑：
     * 1. 无权限 + `RECEIVER_EXPORTED`：仅放行携带信任身份包名/系统 UID 的广播；
     * 2. 带 `android.permission.DUMP`：供无调用包名的 `adb shell am broadcast` 触发。
     */
    fun registerGuarded(
        context: Context,
        filter: IntentFilter,
        tag: String,
        factory: () -> GuardedReceiver,
    ) {
        val openReceiver = factory().apply {
            viaDumpPermission = false
            logTag = tag
        }
        val dumpReceiver = factory().apply {
            viaDumpPermission = true
            logTag = tag
        }
        context.registerReceiver(openReceiver, filter, Context.RECEIVER_EXPORTED)
        context.registerReceiver(dumpReceiver, IntentFilter(filter), PERM_DUMP, null, Context.RECEIVER_EXPORTED)
    }

    fun admit(receiver: GuardedReceiver, intent: Intent?): Boolean {
        if (intent == null) return false
        val uid = receiver.sentFromUid
        if (receiver.viaDumpPermission) {
            return uid == Process.INVALID_UID
        }
        if (uid == Process.INVALID_UID) {
            return false
        }
        if (uid == 0 || uid == Process.SYSTEM_UID || uid == SHELL_UID || uid == Process.myUid()) {
            return true
        }
        val pkg = receiver.sentFromPackage
        if (pkg != null && pkg in trustedPackages) {
            return true
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastRefusedAt > REFUSED_LOG_COOLDOWN_MS) {
            lastRefusedAt = now
            Xp.w("${receiver.logTag}已拦截未授权广播 sender=$pkg uid=$uid")
        }
        return false
    }
}
