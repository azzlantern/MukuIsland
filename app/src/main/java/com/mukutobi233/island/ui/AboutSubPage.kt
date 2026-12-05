package com.mukutobi233.island.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mukutobi233.island.BuildConfig
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val REPO_URL = "https://github.com/azzlantern/MukuIsland"

/**
 * 独立「关于」子页：应用图标与版本、设备运行环境、开源致谢与仓库链接。
 */
@Composable
internal fun AboutSubPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val appIcon = remember(ctx) { loadAppIconBitmap(ctx) }
    val miOsVersion = remember { readMiOsVersion() }
    var showThanksDialog by remember { mutableStateOf(false) }

    GlassPageScaffold(title = "关于", onBack = onBack) {
        item(key = "about_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (appIcon != null) {
                    Image(
                        bitmap = appIcon,
                        contentDescription = "MukuIsland",
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(20.dp)),
                    )
                    Spacer(Modifier.height(14.dp))
                }
                Text(
                    text = "MukuIsland",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        item(key = "about_env") {
            SmallTitle(text = "环境信息", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    BasicComponent(
                        title = "设备型号",
                        summary = Build.MODEL.ifEmpty { "未知设备" },
                    )
                    BasicComponent(
                        title = "系统版本",
                        summary = miOsVersion,
                    )
                    BasicComponent(
                        title = "Android 版本",
                        summary = "Android ${Build.VERSION.RELEASE}",
                    )
                }
            }
        }

        item(key = "about_open_source") {
            SmallTitle(text = "项目与致谢", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    ArrowPreference(
                        title = "致谢",
                        summary = "查看开源项目与灵感致谢",
                        onClick = { showThanksDialog = true },
                    )
                    ArrowPreference(
                        title = "项目地址",
                        summary = "github.com/azzlantern/MukuIsland",
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    if (showThanksDialog) {
        Dialog(onDismissRequest = { showThanksDialog = false }) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "开源协议与致谢",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "本应用基于 GNU AGPL-3.0 协议开源。\n\n" +
                            "致谢灵感来源：\n" +
                            "· HyperTransitIsland（酷安 @往不忆）\n" +
                            "· zyl6932 / HyperMusicCover\n" +
                            "· ColorOS 17 流体云设计参考",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            text = "关闭",
                            onClick = { showThanksDialog = false },
                        )
                    }
                }
            }
        }
    }
}

private fun loadAppIconBitmap(context: Context): ImageBitmap? = runCatching {
    val drawable: Drawable = context.packageManager.getApplicationIcon(context.applicationInfo)
    val size = 192
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    if (drawable is AdaptiveIconDrawable) {
        // 裁去 AdaptiveIcon 外围 1/6 的安全溢流边距（外扩 size/4 使中心 72/108 可视区域正好填满），与系统桌面比例一致
        val bleed = size / 4
        drawable.setBounds(-bleed, -bleed, size + bleed, size + bleed)
    } else {
        drawable.setBounds(0, 0, size, size)
    }
    drawable.draw(canvas)
    bitmap.asImageBitmap()
}.getOrNull()

@SuppressLint("PrivateApi")
private fun readMiOsVersion(): String {
    val prop = runCatching {
        val sysProps = Class.forName("android.os.SystemProperties")
        val get = sysProps.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, "ro.mi.os.version.name", "") as? String)?.trim().orEmpty()
    }.getOrDefault("")
    return prop.ifEmpty { Build.DISPLAY.ifEmpty { Build.VERSION.INCREMENTAL } }
}
