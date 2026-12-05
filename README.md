# MukuIsland

面向 **Xiaomi HyperOS 4**（Android 15+）的高德公交地铁扩展型超级岛模块，支持 **免 Root 双引擎（通知监听 + 无障碍瞬时感知）** 与 **LSPosed Hook（`libxposed` API 102）** 两种协同工作模式。

> [!NOTE]
> 当前 `v0.5.0` 已完成免 Root XMSF 云控绕过、官方标准模版 20 / 10 严格互斥重构、LSPosed 定制毛玻璃分段进度条与地标刷新修复、全新自适应桌面与通知小图标及 Miuix 极简界面重构。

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

## 主要特性 (`v0.5.0`)

- **免 Root 双引擎 + Shizuku XMSF 云控绕过**
  - **LSPosed Hook 模式**：作用域覆盖 `com.android.systemui` 与 `com.autonavi.minimap`，解锁自定义毛玻璃卡片、`bizType=113` 直接注入与 NFC 智能卡出站监听。
  - **免 Root + Shizuku 云控绕过**：通过 `NotificationListenerService` + 仅限高德窗口的 `AccessibilityService` 瞬时感知行程；授权 Shizuku 后在发送标准超级岛前短暂限制 `com.xiaomi.xmsf` 联网绕过云端白名单校验并自动延时恢复，同时提供手动一键恢复系统框架联网与恢复明细弹窗。
  - **官方标准模版 20 / 10 严格互斥重构**：免 Root 模式下自动降级为纯净 `miui.focus.param`（`param_v2`），乘车与换乘阶段使用模版 20（`multiProgressInfo`），候车、出站与步行阶段使用模版 10（`hintInfo.actionInfo`），杜绝组件混拼冲突；修复 `param_island` 窄体挤压使胶囊字形与系统统一。
- **HyperOS 4 定制毛玻璃超级岛卡片**
  - 原生通透流光玻璃质感搭配 `rightEdgeScrim` 日夜护眼遮罩，桌面点击胶囊展开浮窗固定高对比度夜间白字渲染，消除日间黑底黑字问题。
  - **原生同款分段进度条**：乘车与换乘阶段呈现线路色分段胶囊轨道（暗底自动提亮线路色）+ 透明分隔间隙 + 中继圆点 + 竖直亮白/琥珀短线游标 + 终点同心圆靶心；公交候车与步行接驳保留左右两端起终点提示。
  - **3D 城市静态地标与换乘高亮**：结合 GCJ-02 坐标与天文日夜算法自动匹配城市地标（如故宫）或车站插画并四向羽化裁切，异步下载完成后原地自动刷新；支持临近换乘 `换 X` 徽标、候车/出站一键乘车码及 NFC 扣费秒消。
- **全新图标与 Miuix 极简分层控制台**
  - 采用澎湃亮蓝/天青渐层桌面自适应图标（含 `<monochrome>` 单色图层）与独立纯白单色通知小图标（`ic_stat_transit`）。
  - 底部双悬浮胶囊 Tab（**「主页」** + **「设置」**）搭配 **「超级岛与卡片」**（顶部内置实时预览卡）、**「行程与 NFC 联动」**、**「免 Root 与权限」**、**「关于」** 独立子页，模块激活态按需解锁「隐藏桌面图标」与「定制图层」设置。

---

## 环境要求与使用方式

- **系统要求**：Android 15+（`minSdk = 35`，主要围绕 Xiaomi HyperOS 4 适配与真机验证，Release 产物构建架构为 `arm64-v8a`）。
- **免 Root 运行（方案 A + Shizuku）**：
  1. 安装 APK 后在「免 Root 与权限」中授予 **通知发送**、**通知使用权** 与 **无障碍感知**（仅监听高德地图窗口）。
  2. 已安装并启动 Shizuku 的设备可授予授权并启用「云控临时绕过」，免 Root 下发官方标准焦点模板（异常时可通过「恢复系统框架网」兜底）。
- **LSPosed 模块运行**：
  1. 在 LSPosed 管理器中启用 `MukuIsland`。
  2. 保持默认勾选作用域：`com.android.systemui`（系统界面）与 `com.autonavi.minimap`（高德地图）。
  3. 重启对应作用域进程即可解锁定制毛玻璃卡片、3D 城市地标、联程步行合入与 NFC 出站秒消。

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
