package com.mukutobi233.island.sysui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import rikka.shizuku.ShizukuRemoteProcess
import java.lang.reflect.Method

/**
 * 小米 HyperOS 焦点通知（超级岛）权限探测与 Shizuku 免 Root 放行辅助工具。
 */
internal object FocusPermissionHelper {

    private const val FOCUS_PROVIDER_URI = "content://miui.statusbar.notification.public"
    private const val SHIZUKU_MANAGER_PKG = ShizukuProvider.MANAGER_APPLICATION_ID

    private val newProcessMethod: Method? by lazy {
        runCatching {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    data class FocusPermissionState(
        val focusProtocol: Int,
        val canShowFocus: Boolean,
        val canCustomFocus: Boolean?,
        val postNotificationsGranted: Boolean,
        val shizukuInstalled: Boolean,
        val shizukuRunning: Boolean,
        val shizukuGranted: Boolean,
    ) {
        val shizukuReady: Boolean
            get() = shizukuRunning && shizukuGranted
    }

    data class GrantResult(
        val granted: Boolean,
        val message: String,
        val state: FocusPermissionState,
        val detail: String = "",
    )

    fun focusProtocolVersion(context: Context): Int =
        runCatching {
            Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
        }.getOrDefault(0)

    /**
     * 通过小米官方接口 `content://miui.statusbar.notification.public` 查询 `canShowFocus(package)`。
     */
    fun canShowFocus(context: Context): Boolean =
        runCatching {
            val args = Bundle().apply { putString("package", context.packageName) }
            val ret = context.contentResolver.call(
                Uri.parse(FOCUS_PROVIDER_URI),
                "canShowFocus",
                null,
                args,
            )
            ret?.getBoolean("canShowFocus", false) ?: false
        }.getOrDefault(false)

    /**
     * 查询 SystemUI 是否对本包开放自定义焦点布局（`canCustomFocus`）。
     * 异常或接口不存在时返回 `null`。
     */
    fun canCustomFocus(context: Context): Boolean? =
        runCatching {
            val args = Bundle().apply { putString("package", context.packageName) }
            val ret = context.contentResolver.call(
                Uri.parse(FOCUS_PROVIDER_URI),
                "canCustomFocus",
                null,
                args,
            ) ?: return null
            if (ret.containsKey("canCustomFocus")) {
                ret.getBoolean("canCustomFocus", false)
            } else {
                null
            }
        }.getOrNull()

    fun hasPostNotificationsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

    fun isShizukuInstalled(context: Context): Boolean =
        runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_MANAGER_PKG, 0)
            true
        }.getOrDefault(false)

    fun isShizukuRunning(): Boolean =
        runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun isShizukuAuthorized(): Boolean =
        isShizukuRunning() &&
            runCatching {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)

    fun inspect(context: Context): FocusPermissionState = FocusPermissionState(
        focusProtocol = focusProtocolVersion(context),
        canShowFocus = canShowFocus(context),
        canCustomFocus = canCustomFocus(context),
        postNotificationsGranted = hasPostNotificationsPermission(context),
        shizukuInstalled = isShizukuInstalled(context),
        shizukuRunning = isShizukuRunning(),
        shizukuGranted = isShizukuAuthorized(),
    )

    fun requestShizukuPermission(requestCode: Int): Boolean {
        if (!isShizukuRunning()) return false
        return runCatching {
            Shizuku.requestPermission(requestCode)
            true
        }.getOrDefault(false)
    }

    fun openShizukuApp(context: Context): Boolean =
        runCatching {
            val pm = context.packageManager
            val intent = pm.getLaunchIntentForPackage(SHIZUKU_MANAGER_PKG)
                ?: Intent("moe.shizuku.manager.MANAGE_APPLICATIONS").setPackage(SHIZUKU_MANAGER_PKG)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)

    fun addPermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.addRequestPermissionResultListener(listener) }
    }

    fun removePermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
    }

    /**
     * 通过 Shizuku 执行通知授权与焦点通知白名单放行尝试；
     * 若未安装、未启动或当前系统限制 Shell 写入，安全捕获并返回清晰状态说明。
     */
    fun grantFocusWhitelistViaShizuku(
        context: Context,
        requestCode: Int = 1004,
    ): GrantResult {
        val current = inspect(context)
        if (current.canShowFocus && current.postNotificationsGranted) {
            return GrantResult(
                granted = true,
                message = "系统已放行焦点通知权限（canShowFocus=true）",
                state = current,
            )
        }
        if (!current.shizukuInstalled) {
            return GrantResult(
                granted = current.canShowFocus,
                message = "未检测到 Shizuku 应用，请先安装并启动 Shizuku",
                state = current,
            )
        }
        if (!current.shizukuRunning) {
            return GrantResult(
                granted = current.canShowFocus,
                message = "Shizuku 服务未启动，请先打开 Shizuku 激活无线调试授权",
                state = current,
            )
        }
        if (!current.shizukuGranted) {
            val asked = requestShizukuPermission(requestCode)
            return GrantResult(
                granted = current.canShowFocus,
                message = if (asked) {
                    "已请求 Shizuku 授权，请在弹窗允许后再次点击一键放行"
                } else {
                    "无法拉起 Shizuku 授权弹窗，请前往 Shizuku 应用手动允许 MukuIsland"
                },
                state = current,
            )
        }

        val pkg = context.packageName
        val notes = ArrayList<String>()

        if (!current.postNotificationsGranted) {
            notes += runShell("pm grant $pkg ${Manifest.permission.POST_NOTIFICATIONS}", "grant POST_NOTIFICATIONS")
        }
        notes += runShell("cmd appops set $pkg POST_NOTIFICATION allow", "appops POST_NOTIFICATION")

        // 尝试安全向已知焦点通知白名单配置追加本包名（部分 HyperOS 正式版会禁止 uid 2000 写入，捕获异常不崩溃）
        for ((namespace, key) in listOf(
            "global" to "notification_focus_whitelist",
            "secure" to "miui_focus_whitelist",
        )) {
            notes += appendWhitelistSetting(namespace, key, pkg)
        }

        val after = inspect(context)
        val detail = notes.filter { it.isNotEmpty() }.joinToString("；")
        return when {
            after.canShowFocus -> GrantResult(
                granted = true,
                message = "已通过 Shizuku 完成授权检测，系统焦点通知权限已就绪（canShowFocus=true）",
                state = after,
                detail = detail,
            )

            else -> GrantResult(
                granted = false,
                message = "已执行 Shizuku 授权操作，但当前系统限制 Shell 修改焦点云控白名单（canShowFocus=false）；" +
                    "将自动使用官方标准模板尝试下发，或可搭配 LSPosed 完整模式放行。",
                state = after,
                detail = detail,
            )
        }
    }

    private fun appendWhitelistSetting(namespace: String, key: String, pkg: String): String {
        val current = runShell("settings get $namespace $key", "get $key")
        if (current.startsWith("err:") || current.startsWith("fail:")) {
            return "$namespace/$key 读取受限"
        }
        val clean = current.removePrefix("ok:").trim()
        val existing = clean.takeIf { it.isNotEmpty() && it != "null" }.orEmpty()
        val pkgs = existing.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (pkg in pkgs) return "$namespace/$key 已包含"
        val next = (pkgs + pkg).joinToString(",")
        return runShell("settings put $namespace $key $next", "put $key")
    }

    private fun runShell(cmd: String, label: String): String =
        runCatching {
            val m = newProcessMethod ?: return "fail:$label(Shizuku.newProcess 不可用)"
            val proc = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? ShizukuRemoteProcess
                ?: return "fail:$label(进程启动失败)"
            val stdout = proc.inputStream.bufferedReader().use { it.readText().trim() }
            val stderr = proc.errorStream.bufferedReader().use { it.readText().trim() }
            val code = proc.waitFor()
            runCatching { proc.destroy() }
            if (code == 0) {
                "ok:$stdout"
            } else {
                val msg = stderr.ifEmpty { stdout }.ifEmpty { "exit=$code" }
                "fail:$label($msg)"
            }
        }.getOrElse { t ->
            "err:$label(${t.message ?: t.javaClass.simpleName})"
        }
}
