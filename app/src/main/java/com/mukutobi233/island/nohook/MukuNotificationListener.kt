package com.mukutobi233.island.nohook

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.mukutobi233.island.island.TransitIslandManager
import com.mukutobi233.island.prefs.TransitConfig
import com.mukutobi233.island.ui.LsposedBridge
import com.mukutobi233.island.xposed.IpcContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 免 Root（方案 A）通知监听与原始抓包引擎：
 * - 实时捕获高德地图与小米智能卡的标准系统通知；
 * - 通过 PlanACoordinator 与 MukuAccessibilityService 协同接力渲染超级岛；
 * - 保留完整抓包日志队列供真机实测与正则表达式精调。
 */
class MukuNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _connected.value = true
        CaptureStore.add("SYSTEM", "NotificationListenerService 已连接")
        runCatching {
            activeNotifications?.forEach { onNotificationPosted(it) }
        }
    }

    override fun onListenerDisconnected() {
        _connected.value = false
        CaptureStore.add("SYSTEM", "NotificationListenerService 已断开")
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val cfg = LsposedBridge.config.value
        when (sbn.packageName) {
            MI_CARD_PKG -> {
                val extras = sbn.notification.extras ?: return
                val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                    ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
                PlanACoordinator.onMiCardNfcNotification(this, sbn.id, text, cfg)
            }
            IpcContract.PKG_AMAP -> handleAmapNotification(sbn, cfg)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName != IpcContract.PKG_AMAP) return
        PlanACoordinator.onNotificationRemoved(this, sbn.id, LsposedBridge.config.value)
    }

    private fun handleAmapNotification(sbn: StatusBarNotification, cfg: TransitConfig) {
        if (sbn.id == TransitIslandManager.NOTIFICATION_ID) return

        val n = sbn.notification
        val extras = n.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val focusParam = extras?.getString("miui.focus.param").orEmpty()
        val customTexts = if (title.isBlank() && text.isBlank() && bigText.isBlank()) {
            @Suppress("DEPRECATION")
            extractRemoteViewsTexts(n.contentView)
        } else {
            emptyList()
        }

        val snap = AmapNotificationParser.NotifSnapshot(
            id = sbn.id,
            channel = n.channelId.orEmpty(),
            title = title,
            text = text,
            bigText = bigText,
            subText = subText,
            contentTexts = customTexts,
            focusParam = focusParam,
            ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0,
            postedAt = System.currentTimeMillis(),
        )
        PlanACoordinator.onNotificationPosted(this, snap, cfg)
    }

    private fun extractRemoteViewsTexts(rv: RemoteViews?): List<String> {
        if (rv == null) return emptyList()
        return runCatching {
            val ctx = createPackageContext(IpcContract.PKG_AMAP, Context.CONTEXT_IGNORE_SECURITY)
            val container = FrameLayout(ctx)
            val view = rv.apply(ctx, container)
            val out = ArrayList<String>()
            collectTextViews(view, out)
            out
        }.getOrDefault(emptyList())
    }

    private fun collectTextViews(v: View, out: MutableList<String>) {
        if (v is TextView) {
            val t = v.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && out.size < 12) out += t
            return
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) collectTextViews(v.getChildAt(i), out)
        }
    }

    object CaptureStore {
        private const val MAX_LINES = 50
        private val fmt = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
        private val ring = ArrayDeque<String>(MAX_LINES)
        private val _logs = MutableStateFlow("暂无捕获通知（请授权通知使用权后使用高德导航或点击下方模拟按钮）")
        val logs: StateFlow<String> = _logs.asStateFlow()

        @Synchronized
        fun add(tag: String, msg: String) {
            val line = "[${fmt.format(Date())}] [$tag] $msg"
            if (ring.size >= MAX_LINES) ring.removeFirst()
            ring.addLast(line)
            _logs.value = ring.asReversed().joinToString("\n")
        }

        @Synchronized
        fun clear() {
            ring.clear()
            _logs.value = "抓包日志已清空"
        }

        fun dump(): String = _logs.value
    }

    companion object {
        private const val MI_CARD_PKG = "com.miui.tsmclient"

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        fun isPermissionGranted(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            val flat = ComponentName(context, MukuNotificationListener::class.java).flattenToString()
            val shortFlat = "${context.packageName}/${MukuNotificationListener::class.java.name.removePrefix(context.packageName)}"
            return enabled.split(':').any { it.equals(flat, true) || it.equals(shortFlat, true) }
        }

        /**
         * 调试用：直接在本地跑一遍“方案 A 通知解析 -> 渲染超级岛”，验证免 Hook 全链路。
         */
        fun simulateSampleNotification(context: Context, title: String, text: String): String {
            val state = AmapNotificationParser.SessionState()
            val snap = AmapNotificationParser.NotifSnapshot(
                id = 1099665223,
                channel = "COMMON_CHANNEL_ID",
                title = title,
                text = text,
                ongoing = false,
                postedAt = System.currentTimeMillis(),
            )
            val res = AmapNotificationParser.parseAmap(snap, state)
            CaptureStore.add("SIM", "title=\"$title\" text=\"$text\" -> $res")
            return when (res) {
                is AmapNotificationParser.ParseResult.TransitEntity -> {
                    val kind = TransitIslandManager.update(context, res.json, LsposedBridge.config.value) {
                        TransitIslandManager.update(context, res.json, LsposedBridge.config.value)
                    }
                    "解析成功 (${res.summary}) -> 上岛 kind=$kind"
                }
                else -> "未触发公交地铁卡: $res"
            }
        }
    }
}
