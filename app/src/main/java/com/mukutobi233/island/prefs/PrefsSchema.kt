package com.mukutobi233.island.prefs

import android.content.SharedPreferences

/**
 * 胶囊展示密度：
 * - [COMPACT] 仅展示线路色标 + 余站/倒计时
 * - [STANDARD] 附带下一站名或关键转向提示
 */
enum class CapsuleDensity(val value: Int) {
    COMPACT(0),
    STANDARD(1);

    companion object {
        fun fromValue(v: Int): CapsuleDensity =
            entries.firstOrNull { it.value == v } ?: STANDARD
    }
}

/**
 * 卡片渲染模式：
 * - [CUSTOM_HYPER] 使用 HyperOS 4 原生风格自定义 RemoteViews (`miui.focus.param.custom`)
 * - [SYSTEM_TEMPLATE] 回退系统 `template_v2` 焦点通知模板
 */
enum class CardRenderMode(val value: Int) {
    CUSTOM_HYPER(0),
    SYSTEM_TEMPLATE(1);

    companion object {
        fun fromValue(v: Int): CardRenderMode =
            entries.firstOrNull { it.value == v } ?: CUSTOM_HYPER
    }
}

/**
 * 数据源工作引擎模式：
 * - [AUTO] 检测到高德 Hook 活跃时走全量底层窃听，否则自动切入免 Root 通知监听（方案 A）
 * - [LSPOSED_ONLY] 仅使用 LSPosed Hook（不从通知监听接管高德）
 * - [NOTIFICATION_ONLY] 强制仅用方案 A 通知监听（便于测试免 Root 体验）
 */
enum class EngineMode(val value: Int) {
    AUTO(0),
    LSPOSED_ONLY(1),
    NOTIFICATION_ONLY(2);

    companion object {
        fun fromValue(v: Int): EngineMode =
            entries.firstOrNull { it.value == v } ?: AUTO
    }
}

/**
 * 一键乘车码快捷按钮点击跳转目标：
 * - [ALIPAY] 支付宝乘车码（优先直达扫码页，未安装则回退高德）
 * - [AMAP] 高德地图内置乘车码
 * - [MI_WALLET] 小米钱包 / 智能交通卡界面
 */
enum class QrTarget(val value: Int) {
    ALIPAY(0),
    AMAP(1),
    MI_WALLET(2);

    companion object {
        fun fromValue(v: Int): QrTarget =
            entries.firstOrNull { it.value == v } ?: ALIPAY
    }
}

/**
 * 跨进程共享的完整配置快照。
 * App 通过 `XposedService.getRemotePreferences` 写入，被 Hook 进程通过 `XposedInterface` 实时订阅。
 */
data class TransitConfig(
    val enabled: Boolean = true,
    val engineMode: EngineMode = EngineMode.AUTO,
    val capsuleDensity: CapsuleDensity = CapsuleDensity.STANDARD,
    val nearStopHighlight: Int = 1,
    val cardRenderMode: CardRenderMode = CardRenderMode.CUSTOM_HYPER,
    val landmarkEnabled: Boolean = true,
    val showProgressNodes: Boolean = true,
    val showExitBadge: Boolean = true,
    val showWalkButton: Boolean = true,
    val showQrShortcut: Boolean = true,
    val qrTarget: QrTarget = QrTarget.ALIPAY,
    val unifyWalkIsland: Boolean = true,
    val nfcAutoDismiss: Boolean = true,
    val subwayExitTimeoutSec: Int = 300,
    val shizukuXmsfBypass: Boolean = true,
    val hideLauncherIcon: Boolean = false,
    val commuteLearnPlaceholder: Boolean = false,
    val verboseLog: Boolean = false,
) {
    fun writeTo(editor: SharedPreferences.Editor) {
        editor.putBoolean(PrefsSchema.KEY_ENABLED, enabled)
        editor.putInt(PrefsSchema.KEY_ENGINE_MODE, engineMode.value)
        editor.putInt(PrefsSchema.KEY_CAPSULE_DENSITY, capsuleDensity.value)
        editor.putInt(PrefsSchema.KEY_NEAR_STOP_HIGHLIGHT, nearStopHighlight.coerceIn(0, 2))
        editor.putInt(PrefsSchema.KEY_CARD_RENDER_MODE, cardRenderMode.value)
        editor.putBoolean(PrefsSchema.KEY_LANDMARK_ENABLED, landmarkEnabled)
        editor.putBoolean(PrefsSchema.KEY_SHOW_PROGRESS_NODES, showProgressNodes)
        editor.putBoolean(PrefsSchema.KEY_SHOW_EXIT_BADGE, showExitBadge)
        editor.putBoolean(PrefsSchema.KEY_SHOW_WALK_BUTTON, showWalkButton)
        editor.putBoolean(PrefsSchema.KEY_SHOW_QR_SHORTCUT, showQrShortcut)
        editor.putInt(PrefsSchema.KEY_QR_TARGET, qrTarget.value)
        editor.putBoolean(PrefsSchema.KEY_UNIFY_WALK_ISLAND, unifyWalkIsland)
        editor.putBoolean(PrefsSchema.KEY_NFC_AUTO_DISMISS, nfcAutoDismiss)
        editor.putInt(PrefsSchema.KEY_SUBWAY_EXIT_TIMEOUT_SEC, subwayExitTimeoutSec.coerceIn(30, 600))
        editor.putBoolean(PrefsSchema.KEY_SHIZUKU_XMSF_BYPASS, shizukuXmsfBypass)
        editor.putBoolean(PrefsSchema.KEY_HIDE_LAUNCHER_ICON, hideLauncherIcon)
        editor.putBoolean(PrefsSchema.KEY_COMMUTE_LEARN, commuteLearnPlaceholder)
        editor.putBoolean(PrefsSchema.KEY_VERBOSE_LOG, verboseLog)
    }
}

object PrefsSchema {
    const val GROUP_NAME = "mukuisland_settings"
    const val LOCAL_PREFS = "mukuisland_local"

    const val KEY_ENABLED = "enabled"
    const val KEY_ENGINE_MODE = "engine_mode"
    const val KEY_CAPSULE_DENSITY = "capsule_density"
    const val KEY_NEAR_STOP_HIGHLIGHT = "near_stop_highlight"
    const val KEY_CARD_RENDER_MODE = "card_render_mode"
    const val KEY_LANDMARK_ENABLED = "landmark_enabled"
    const val KEY_SHOW_PROGRESS_NODES = "show_progress_nodes"
    const val KEY_SHOW_EXIT_BADGE = "show_exit_badge"
    const val KEY_SHOW_WALK_BUTTON = "show_walk_button"
    const val KEY_SHOW_QR_SHORTCUT = "show_qr_shortcut"
    const val KEY_QR_TARGET = "qr_target"
    const val KEY_UNIFY_WALK_ISLAND = "unify_walk_island"
    const val KEY_NFC_AUTO_DISMISS = "nfc_auto_dismiss"
    const val KEY_SUBWAY_EXIT_TIMEOUT_SEC = "subway_exit_timeout_sec"
    const val KEY_SHIZUKU_XMSF_BYPASS = "shizuku_xmsf_bypass"
    const val KEY_HIDE_LAUNCHER_ICON = "hide_launcher_icon"
    const val KEY_COMMUTE_LEARN = "commute_learn"
    const val KEY_VERBOSE_LOG = "verbose_log"

    fun readFrom(prefs: SharedPreferences): TransitConfig = TransitConfig(
        enabled = prefs.getBoolean(KEY_ENABLED, true),
        engineMode = EngineMode.fromValue(
            prefs.getInt(KEY_ENGINE_MODE, EngineMode.AUTO.value)
        ),
        capsuleDensity = CapsuleDensity.fromValue(
            prefs.getInt(KEY_CAPSULE_DENSITY, CapsuleDensity.STANDARD.value)
        ),
        nearStopHighlight = prefs.getInt(KEY_NEAR_STOP_HIGHLIGHT, 1).coerceIn(0, 2),
        cardRenderMode = CardRenderMode.fromValue(
            prefs.getInt(KEY_CARD_RENDER_MODE, CardRenderMode.CUSTOM_HYPER.value)
        ),
        landmarkEnabled = prefs.getBoolean(KEY_LANDMARK_ENABLED, true),
        showProgressNodes = prefs.getBoolean(KEY_SHOW_PROGRESS_NODES, true),
        showExitBadge = prefs.getBoolean(KEY_SHOW_EXIT_BADGE, true),
        showWalkButton = prefs.getBoolean(KEY_SHOW_WALK_BUTTON, true),
        showQrShortcut = prefs.getBoolean(KEY_SHOW_QR_SHORTCUT, true),
        qrTarget = QrTarget.fromValue(prefs.getInt(KEY_QR_TARGET, QrTarget.ALIPAY.value)),
        unifyWalkIsland = prefs.getBoolean(KEY_UNIFY_WALK_ISLAND, true),
        nfcAutoDismiss = prefs.getBoolean(KEY_NFC_AUTO_DISMISS, true),
        subwayExitTimeoutSec = prefs.getInt(KEY_SUBWAY_EXIT_TIMEOUT_SEC, 300).coerceIn(30, 600),
        shizukuXmsfBypass = prefs.getBoolean(KEY_SHIZUKU_XMSF_BYPASS, true),
        hideLauncherIcon = prefs.getBoolean(KEY_HIDE_LAUNCHER_ICON, false),
        commuteLearnPlaceholder = prefs.getBoolean(KEY_COMMUTE_LEARN, false),
        verboseLog = prefs.getBoolean(KEY_VERBOSE_LOG, false),
    )
}
