package com.mukutobi233.island.sysui

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.service.notification.StatusBarNotification
import com.mukutobi233.island.amap.TransitCodes
import com.mukutobi233.island.xposed.IpcContract
import com.mukutobi233.island.xposed.Xp
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 在 SystemUI 监听小米智能卡（`com.miui.tsmclient`）出站扣费通知，
 * 匹配 `<进站> -> <出站>：X元` 后立即通知高德进程提前结束地铁出站保留卡。
 */
internal object NfcExitMonitor {
    private const val TAG = "NfcExit: "
    private const val NOTIF_COLLECTION =
        "com.android.systemui.statusbar.notification.collection.NotifCollection"
    private const val MI_CARD_PKG = "com.miui.tsmclient"

    private val hooked = AtomicBoolean(false)

    @Volatile
    private var lastFareText: String = ""

    @Volatile
    private var appContext: Context? = null

    fun attachContext(ctx: Context) {
        appContext = ctx
    }

    fun isHooked(): Boolean = hooked.get()

    fun lastFare(): String = lastFareText

    fun install(cl: ClassLoader) {
        runCatching {
            val cls = Xp.findClass(NOTIF_COLLECTION, cl)
            Xp.hookAll("sysui.nfc_exit.post", cls, "postNotification") { chain ->
                val out = chain.proceed()
                val sbn = chain.args.firstOrNull { it is StatusBarNotification } as? StatusBarNotification
                if (sbn?.packageName == MI_CARD_PKG) {
                    val extras = sbn.notification.extras
                    val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                        ?: extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                    val summary = TransitCodes.parseNfcExitRoute(text)
                    if (summary != null) {
                        lastFareText = text.orEmpty().trim()
                        Xp.mainHandler().post { dispatchExited(summary) }
                    }
                }
                out
            }
            hooked.set(true)
            Xp.log("${TAG}已挂载小米智能卡出站扣费监听")
        }.onFailure { t ->
            Xp.w("${TAG}挂载 NotifCollection 失败: $t")
        }
    }

    private fun dispatchExited(route: String) {
        if (!Xp.config.nfcAutoDismiss) {
            Xp.d("${TAG}已捕获扣费通知 [$route]，但用户关闭了 NFC 自动消卡")
            return
        }
        val ctx = appContext ?: return
        Xp.log("${TAG}捕获 NFC 出站扣费 [$route]，通知高德秒消出站卡")
        runCatching {
            IpcContract.send(
                ctx,
                Intent(IpcContract.ACTION_AMAP_CMD)
                    .setPackage(IpcContract.PKG_AMAP)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra("transit", "exited")
                    .putExtra("why", "nfc:$route"),
            )
        }.onFailure { t ->
            Xp.w("${TAG}发送出站广播失败: $t")
        }
    }
}
