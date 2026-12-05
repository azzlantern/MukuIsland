package com.mukutobi233.island.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mukutobi233.island.amap.TransitSamples
import com.mukutobi233.island.island.TransitIslandManager
import com.mukutobi233.island.nohook.MukuNotificationListener
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

class DebugActivity : ComponentActivity() {
    private val notifLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MukuIslandTheme {
                DebugScreen(
                    onEnsureNotifPermission = {
                        val granted = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        granted
                    },
                    onBack = ::finish,
                )
            }
        }
    }
}

@Composable
private fun DebugScreen(
    onEnsureNotifPermission: () -> Boolean,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val captureLog by MukuNotificationListener.CaptureStore.logs.collectAsState()
    var output by remember { mutableStateOf("正在查询宿主进程...") }

    suspend fun refreshStatus() {
        val sysui = LsposedBridge.querySystemUi(ctx, withTail = true) ?: "SystemUI 未响应"
        val amap = LsposedBridge.queryAmap(ctx) ?: "高德未运行或未在作用域"
        output = "$sysui\n\n$amap"
    }

    LaunchedEffect(Unit) { refreshStatus() }

    GlassPageScaffold(title = "实车调试与日志", onBack = onBack) {
        item(key = "local_island") {
            SmallTitle(text = "真机直推超级岛（不启动高德即可验证 UI 与权限）", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    BasicComponent(
                        title = "推送「乘车中（余1站换乘）」到真机",
                        summary = "走 MukuIsland 自身权限直接测试 SystemUI `canCustomFocus` 与 4 套 RemoteViews",
                        onClick = {
                            if (onEnsureNotifPermission()) {
                                val kind = TransitIslandManager.update(
                                    ctx,
                                    TransitSamples.DEMO_METRO_RIDING,
                                    LsposedBridge.config.value,
                                )
                                output = "本机推送完成: kind=$kind\n（提示：需已启用模块并重启 SystemUI 才可折叠上岛）"
                            } else {
                                output = "已请求通知权限，授权后再次点击即可测试上岛"
                            }
                        },
                    )
                    BasicComponent(
                        title = "推送「地铁出站 B 口（含故宫地标测试）」",
                        summary = "验证 807×378 静态 PNG 地标在线下载、羽化裁剪与深色毛玻璃融合",
                        onClick = {
                            if (onEnsureNotifPermission()) {
                                val kind = TransitIslandManager.update(
                                    ctx,
                                    TransitSamples.DEMO_ARRIVAL,
                                    LsposedBridge.config.value,
                                )
                                output = "本机出站卡+地标推送完成: kind=$kind"
                            }
                        },
                    )
                    BasicComponent(
                        title = "收起本机测试岛",
                        onClick = {
                            TransitIslandManager.cancel(ctx)
                            output = "已撤回本机测试通知"
                        },
                    )
                }
            }
        }

        item(key = "nohook_capture") {
            SmallTitle(text = "方案 A：免 Root 通知监听与抓包台", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    BasicComponent(
                        title = "模拟高德 56 路候车通知（方案 A 直出）",
                        summary = "按真实格式「到达芙蓉桥 / 请乘坐56路,开往南湖汽车站方向,在海赋长兴下车」测试解析上岛",
                        onClick = {
                            if (onEnsureNotifPermission()) {
                                output = MukuNotificationListener.simulateSampleNotification(
                                    ctx,
                                    "到达芙蓉桥",
                                    "请乘坐56路,开往南湖汽车站方向,在海赋长兴下车",
                                )
                            }
                        },
                    )
                    BasicComponent(
                        title = "模拟高德地铁 1 号线准备下车通知",
                        summary = "按「即将到达天安门东(B口) / 乘坐地铁1号线,还有1站下车」测试免 Hook 地铁渲染",
                        onClick = {
                            if (onEnsureNotifPermission()) {
                                output = MukuNotificationListener.simulateSampleNotification(
                                    ctx,
                                    "即将到达天安门东(B口)",
                                    "乘坐地铁1号线,还有1站下车",
                                )
                            }
                        },
                    )
                    BasicComponent(
                        title = "查看已捕获的真实通知原文",
                        summary = "把监听到的高德与小米智能卡原始通知内容输出到下方控制台",
                        onClick = {
                            output = captureLog
                        },
                    )
                    BasicComponent(
                        title = "清空通知抓包日志",
                        onClick = {
                            MukuNotificationListener.CaptureStore.clear()
                            output = "抓包日志已清空"
                        },
                    )
                }
            }
        }

        item(key = "amap_ctrl") {
            SmallTitle(text = "高德宿主通道实时控制台", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    BasicComponent(
                        title = "由高德进程发送模拟超级岛",
                        summary = "触发高德内置样本（验证 com.autonavi.minimap -> 1239 通路）",
                        onClick = {
                            scope.launch {
                                output = LsposedBridge.queryAmap(ctx) { it.putExtra("transit", "demo") }
                                    ?: "高德进程未响应"
                            }
                        },
                    )
                    BasicComponent(
                        title = "模拟 NFC 扣费出站（触发秒消）",
                        summary = "相当于 SystemUI 捕获 com.miui.tsmclient 扣费通知后的回调",
                        onClick = {
                            scope.launch {
                                output = LsposedBridge.queryAmap(ctx) {
                                    it.putExtra("transit", "exited").putExtra("why", "debug_nfc")
                                } ?: "高德进程未响应"
                            }
                        },
                    )
                    BasicComponent(
                        title = "回放最近一次实车行程",
                        summary = "按 10 倍速重放高德 103/113 抓包缓存，验证里程碑流转",
                        onClick = {
                            scope.launch {
                                output = LsposedBridge.queryAmap(ctx) { it.putExtra("transit", "sim") }
                                    ?: "高德进程未响应"
                            }
                        },
                    )
                    BasicComponent(
                        title = "查看高德最新原始 JSON 载荷（Ledger）",
                        onClick = {
                            scope.launch {
                                output = LsposedBridge.queryAmap(ctx) { it.putExtra("ledger", true) }
                                    ?: "高德进程未响应"
                            }
                        },
                    )
                    BasicComponent(
                        title = "刷新 SystemUI 与高德状态快照",
                        onClick = {
                            scope.launch { refreshStatus() }
                        },
                    )
                }
            }
        }

        item(key = "output") {
            SmallTitle(text = "实时输出", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Text(
                    text = output,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        item(key = "capture_live") {
            SmallTitle(text = "高德 / 智能卡通知实时抓包流（最近 50 条）", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Text(
                    text = captureLog,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
    }
}
