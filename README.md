# MukuIsland

面向 **Xiaomi HyperOS 4**（Android 15+）的高德公交地铁扩展型超级岛模块，支持 **免 Root 双引擎（通知监听 + 无障碍瞬时感知）** 与 **LSPosed Hook（`libxposed` API 102）** 两种协同工作模式。

> [!NOTE]
> 当前 `v0.4.0` 为公开开源迭代版本，已完成免 Root 标准焦点模板自动降级、Shizuku 焦点权限集成与 Miuix 分层界面重构，卡片视觉细节仍在持续打磨中。

---

## 致谢与灵感借鉴

本项目在立项与功能演进过程中受到了以下优秀作品与系统设计的启发：

- **`HyperTransitIsland`** — 作者：**酷安@往不忆**
  本项目最早的核心灵感来源之一，借鉴了其围绕小米澎湃 OS 焦点通知协议实现高德公交/地铁超级岛展示、一键乘车码快捷入口及行程状态组织等思路。
- **[zyl6932/HyperMusicCover](https://github.com/zyl6932/HyperMusicCover)**（`AGPL-3.0`）
  借鉴并优化公交地铁接入超级岛的实现参考，同时学习了其面向 HyperOS 4 的 `libxposed`（API 102）模块化结构与 Miuix 玻璃质感设置界面表达。
- **ColorOS 17 流体云（融合导航）**
  参考了进站/出站时机动态露出乘车码、剩余时间与到达时刻锚点、3D 车站/地标插画柔和融入等交互设计理念。

---

## 主要特性 (`v0.4.0`)

- **免 Root 双引擎 + Shizuku 焦点权限联动**
  - **LSPosed Hook 模式**：静态作用域覆盖 `com.android.systemui` 与 `com.autonavi.minimap`，解锁自定义毛玻璃卡片与完整实时数据流。
  - **免 Root + Shizuku 方案 A**：支持 `NotificationListenerService` + 仅限高德窗口的 `AccessibilityService` 瞬时感知；集成 `Shizuku` 与小米 `canShowFocus` 官方接口探测并尝试一键放行标准焦点通知。
  - **官方标准模板自动降级**：免 Root 模式下自动降级为纯净 `miui.focus.param`（`param_v2`），完整补齐 `business` 场景字段、公交候车来车 `progressInfo` 进度条，以及候车/临近出站场景的标准 `乘车码` Action 快捷按钮。
- **HyperOS 4 自定义毛玻璃超级岛卡片**
  - 保留系统原生透底毛玻璃质感，日间/夜间/展开态随系统深浅色自适应，搭配 `rightEdgeScrim` 日夜护眼托底。
  - **极简纯白几何进度条**：`16dp` 窄条高度，`3.5dp` 细胶囊底轨 + 纯白高亮轨 + `5.5dp` 与下方站名 1 对 1 对齐的站点圆点 + `9.5dp` 发光当前位置指示器，深浅底双适配。
  - **换乘与到站防碰撞**：顶部 `[线路]` 胶囊去重、剩余站数与 ETA/到达时刻锚点、临近下车高亮；末站兼有出口徽章与乘车码按钮时自动互斥展示并将出口提示融入引导文案。
  - **3D 车站与城市静态地标融合**：结合 GCJ-02 坐标与天文日夜算法自动匹配城市地标或日/夜默认车站插画，经四向柔和透明羽化与右上角 `SRC_IN` 圆角裁切。
  - **动态一键乘车码与 NFC 出站消卡**：候车或临近出站动态露出快捷扫码入口（支持支付宝 / 高德 / 小米钱包），监听小米智能卡（`com.miui.tsmclient`）出站扣费通知自动秒消并带兜底时长。
- **Miuix 分层控制台与调试面板**
  - 采用悬浮毛玻璃底栏 + `HorizontalPager` 划分为 **「概览」**（紧凑 5 态芯片、按需折叠权限引导、五态实时预览、总开关与二级入口）与 **「设置」**（全权限自检、隐藏图标防失联防呆与关于信息），并提供 **「卡片外观与胶囊定制」**、**「行程联动与 NFC 消卡」** 两个条件折叠二级子页及 `DebugActivity` 抓包调试台。

---

## 环境要求与使用方式

- **系统要求**：Android 15+（`minSdk = 35`，主要围绕 Xiaomi HyperOS 4 适配与真机验证，Release 产物构建架构为 `arm64-v8a`）。
- **免 Root 运行（方案 A + Shizuku）**：
  1. 安装 APK 后在应用内授予 **通知发送权限**、**通知使用权** 与 **无障碍瞬时感知**（仅监听高德地图窗口）。
  2. 在「设置」或「概览」权限检测中查看 `canShowFocus` 状态，已启动 Shizuku 的设备可一键请求授权并尝试免 Root 放行焦点白名单，下发时自动降级为官方标准焦点模板（支持乘车码按钮与候车进度）。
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
