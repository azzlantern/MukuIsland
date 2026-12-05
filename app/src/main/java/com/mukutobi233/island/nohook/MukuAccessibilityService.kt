package com.mukutobi233.island.nohook

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.mukutobi233.island.ui.LsposedBridge
import com.mukutobi233.island.xposed.IpcContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 免 Root 无障碍瞬时采集服务：
 * 仅声明监听高德地图 (`com.autonavi.minimap`) 的窗口变动事件，
 * 在用户刚点击高德「开始导航」进入公交/地铁导航状态时毫秒级提取路线与实时车况并立刻弹窗上岛。
 */
class MukuAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val scanRunnable = Runnable { inspectActiveAmapWindow() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        _connected.value = true
        MukuNotificationListener.CaptureStore.add("SYSTEM", "MukuAccessibilityService 已连接")
        handler.postDelayed(scanRunnable, 200L)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.packageName?.toString() != IpcContract.PKG_AMAP) return
        handler.removeCallbacks(scanRunnable)
        handler.postDelayed(scanRunnable, 280L)
    }

    override fun onInterrupt() {
        handler.removeCallbacks(scanRunnable)
    }

    override fun onDestroy() {
        handler.removeCallbacks(scanRunnable)
        _connected.value = false
        MukuNotificationListener.CaptureStore.add("SYSTEM", "MukuAccessibilityService 已断开")
        super.onDestroy()
    }

    private fun inspectActiveAmapWindow() {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return
        if (root.packageName?.toString() != IpcContract.PKG_AMAP) return

        val lines = ArrayList<String>(48)
        runCatching {
            collectSemanticTexts(root, lines, depth = 0)
        }
        if (lines.isEmpty()) return
        PlanACoordinator.onAccessibilityScreen(this, lines, LsposedBridge.config.value)
    }

    private fun collectSemanticTexts(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > MAX_TREE_DEPTH || out.size >= MAX_COLLECTED_LINES) return
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= MAX_COLLECTED_LINES) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            collectSemanticTexts(child, out, depth + 1)
        }
    }

    companion object {
        private const val MAX_TREE_DEPTH = 20
        private const val MAX_COLLECTED_LINES = 140

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        fun isPermissionEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            val fullName = ComponentName(context, MukuAccessibilityService::class.java).flattenToString()
            val shortName = "${context.packageName}/${MukuAccessibilityService::class.java.name.removePrefix(context.packageName)}"
            return enabled.split(':').any { it.equals(fullName, true) || it.equals(shortName, true) }
        }
    }
}
