# MukuIsland

面向 **Xiaomi HyperOS 4**（Android 15+）的高德公交地铁扩展型超级岛模块，支持 **免 Root 双引擎（通知监听 + 无障碍瞬时感知）** 与 **LSPosed Hook（`libxposed` API 102）** 两种协同工作模式。

> [!NOTE]
> 当前 `v0.3.0` 为早期可用开源版本，整体视觉与交互细节仍在持续迭代打磨中，欢迎反馈建议与参与改进。

---

## 致谢与灵感借鉴

本项目在立项与功能演进过程中受到了以下优秀作品与系统设计的启发：

- **`HyperTransitIsland`（应用显示名：`公交地铁上岛`，`com.xiaomi.transitisland`）** — 作者：**酷安@往不忆**
  本项目最早的核心灵感来源之一，借鉴了其围绕小米澎湃 OS 焦点通知协议实现高德公交/地铁超级岛展示、一键乘车码快捷入口及行程状态组织等思路。
- **[zyl6932/HyperMusicCover](https://github.com/zyl6932/HyperMusicCover)**（`AGPL-3.0`）
  借鉴学习了其面向 HyperOS 4 的 `libxposed`（API 102）模块化结构、Miuix 玻璃质感设置界面表达，以及公交地铁接入超级岛的实现参考。
- **ColorOS 17 流体云（融合导航）**
  参考了进站/出站时机动态露出乘车码、剩余时间与到达时刻锚点、3D 车站/地标插画柔和融入等交互设计理念。

---

## 主要特性 (`v0.3.0`)

- **免 Root 双引擎自动协同**
  - **LSPosed Hook 模式**：静态作用域覆盖 `com.android.systemui` 与 `com.autonavi.minimap`，拦截高德完整公交/地铁/步行导航数据流并辅助放行焦点通知呈现能力。
  - **免 Root 方案 A 模式**：通过 `NotificationListenerService` 监听高德到站/步骑行通知，并配合仅限高德窗口的 `AccessibilityService` 在点击开启导航时瞬时解析线路与站点弹岛，支持 `AUTO` / `LSPOSED_ONLY` / `NOTIFICATION_ONLY` 引擎切换。
- **HyperOS 4 自定义毛玻璃超级岛卡片**
  - 保留系统原生透底毛玻璃质感，采用 `RemoteViews` 原生字体渲染，不拉伸变形。
  - **极简纯白几何进度条**：`16dp` 窄条高度，`3.5dp` 细胶囊底轨 + 纯白高亮轨 + `5.5dp` 与下方站名 1 对 1 对齐的站点圆点 + `9.5dp` 发光当前位置指示器，深浅底双适配。
  - **换乘与到站语义清晰化**：顶部 `[线路]` 胶囊去重、剩余站数与预计到达时间锚点、临近下车高亮与换乘线号彩色小胶囊。
  - **3D 车站与城市静态地标融合**：结合 GCJ-02 坐标与天文日夜算法自动匹配城市地标或日/夜默认车站插画，经四向柔和透明羽化与右上角 `SRC_IN` 圆角裁切，杜绝亮底溢色或露直角问题。
  - **动态一键乘车码快捷入口**：仅在进站候车或临近出站场景下于卡片右下角显示 `34dp` 半透明圆形按钮（乘车途中自动隐藏），支持跳转支付宝乘车码、高德乘车码或小米钱包。
  - **NFC 刷卡出站自动消卡**：监听小米智能卡（`com.miui.tsmclient`）出站扣费通知实现秒消，并带有出站超时兜底机制。
- **应用内交互预览与实车调试面板**
  - 首页内置 **超级岛与卡片效果预览**（支持切换公交候车、乘车、换乘、出站 NFC、步行五种状态）。
  - 提供实车调试与载荷抓包台，支持无高德环境直推测试岛、模拟方案 A 通知与排查日志。

---

## 环境要求与使用方式

- **系统要求**：Android 15+（`minSdk = 35`，主要围绕 Xiaomi HyperOS 4 适配与真机验证，Release 产物构建架构为 `arm64-v8a`）。
- **免 Root 运行（方案 A）**：
  1. 安装 APK 后在应用内授予 **通知权限**、**通知使用权** 与 **无障碍瞬时感知**（仅监听高德地图窗口）。
  2. 引擎模式保持 `AUTO` 或设为 `NOTIFICATION_ONLY`，在高德地图发起公交/地铁导航即可自动捕获并尝试展示通知/超级岛（部分未获焦点白名单的系统环境需配合系统权限或 LSPosed 使用）。
- **LSPosed 模块运行**：
  1. 在 LSPosed 管理器中启用 `MukuIsland`。
  2. 保持默认勾选作用域：`com.android.systemui`（系统界面）与 `com.autonavi.minimap`（高德地图）。
  3. 重启作用域或重新启动对应应用即可进入完整数据驱动模式。

---

## 本地构建与测试

- 工具链：Gradle `9.6.0` · AGP `9.2.1` · Kotlin `2.4.0` · Java `17`
- 确保 `local.properties` 配置了本机 Android SDK（`sdk.dir=...`）。

```bash
# 运行单元测试
./gradlew testDebugUnitTest

# 编译 Release APK
./gradlew assembleRelease
```

如需正式签名打包，可在项目根目录创建 `keystore.properties`（已被 `.gitignore` 忽略），或通过环境变量 `SIGNING_STORE_FILE`、`SIGNING_STORE_PASSWORD`、`SIGNING_KEY_ALIAS`、`SIGNING_KEY_PASSWORD` 提供签名参数。

---

## 开源协议与声明

- 本项目基于 **[GNU Affero General Public License v3.0 (AGPL-3.0)](LICENSE)** 开源。
- 本项目为个人开源学习与出行效率探索工具，与小米、高德地图、OPPO、支付宝等品牌或官方服务无任何关联。
