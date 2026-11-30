# 移植指南（Porting）

这份文档讲**怎么把 Block Finder 搬到别的 MC 版本 / 加载器**，内容与当前代码（**v2.8.1**）同步。
功能与配置说明见 `README.md`；改版记录也在 `README.md` 的 CHANGELOG。

当前基线：**Minecraft 1.20.1 + Forge 47.4.28 + Java 17**，纯客户端模组（`clientSideOnly=true`），
不注册任何方块/物品/实体，只读客户端世界数据。

---

## 0. 一页速览

| 项 | 值 |
| --- | --- |
| 目标版本 | 1.20.1 |
| 当前版本 | 2.8.1（`gradle.properties` 的 `mod_version`） |
| 加载器 | Forge 47.x（`forge_version_range=[47,)`） |
| Java | 17 |
| 映射 | official |
| 依赖 | Forge + JUnit；**Curios 为 `compileOnly`**（运行可选，不装 Curios 也能启动，饰品界面自动隐藏） |
| 入口 | `com.blockfinder.BlockFinder`（`@Mod`） |
| 配置 | `config/blockfinder.json`（Gson 手写，不走 Forge Config API） |
| 产物 | `build/libs/blockfinder-<mod_version>.jar` |

**移植的三个硬点**：世界渲染（`HighlightRenderer`）、GUI/Screen 事件（`ClientEvents` + 各 Screen）、
注册表/数据组件 API（`InfoProvider`、交易缓存、物品图标）。其余逻辑基本都是纯 Java。

---

## 1. 代码地图

行数按 v1.80.0 统计，仅用于估算移植工作量。

### 入口与配置

| 文件 | 行数 | 职责 | 难度 |
| --- | --- | --- | --- |
| `BlockFinder.java` | 26 | `@Mod` 入口，加载配置 | 低 |
| `BlockFinderConfig.java` | 317 | Gson 配置：目标、颜色、扫描、HUD、总览、黑名单、背包按钮、追踪开关 | 低 |

### 搜索/数据层（尽量保持纯逻辑）

| 文件 | 行数 | 职责 | 难度 |
| --- | --- | --- | --- |
| `search/BlockFilter.java` | 319 | 方块 id / `#tag` / 状态表达式解析 | 低 |
| `search/EntityFilter.java` | 151 | 实体 id / `#tag` / `*` 解析 | 低 |
| `search/LootContainers.java` | 50 | 战利品容器识别（含 Quark 木箱、Lootr），供 `loot` 别名使用 | 无 |
| `search/SearchIndex.java` | 170 | 搜索结果索引、排序、懒加载图标 | 低 |
| `search/Pinyin.java` | 135 | 离线拼音表（`assets/blockfinder/pinyin.txt`） | 低 |
| `search/CountLedger.java` | 119 | 按区块计数账本（纯 Java、可单测） | **无** |
| `search/SearchManager.java` | 672 | 区块增量扫描、环形扫描、计数、黑名单、最近 N、稀有告警 | **高** |
| `search/EntitySearchManager.java` | 267 | 实体扫描、发光标记与还原 | 中 |
| `util/TextMatch.java` | 113 | 纯字符串打分（索引与测试共用） | 无 |
| `util/Tr.java` | 17 | 运行时翻译（中文原文即 key，`I18n.get`） | 无 |
| `util/NearestSelector.java` | 80 | 有界最近 N 选择（扫描用） | 无 |

### 客户端逻辑

| 文件 | 行数 | 职责 | 难度 |
| --- | --- | --- | --- |
| `client/KeyBinds.java` | 72 | 8 个按键 | 中 |
| `client/ClientSetup.java` | 29 | 注册按键（mod bus） | 中 |
| `client/ClientEvents.java` | 803 | tick、HUD、追踪、到达提示、屏幕按钮、快速添加、快捷键、G 抓取、屏幕打开/关闭钩子 | 中 |
| `client/HighlightRenderer.java` | 594 | 世界渲染：填充、线框、粗线带、标签、追踪箭头 | **高** |
| `client/EntityTracker.java` | 193 | 追踪单个实体/路点（按 id 解析、手动/自动标记、模式） | 低 |
| `client/BlockCensus.java` | 163 | 总览页专用扫描器（时间片、跳过流体/植物、黑名单） | 中 |
| `client/Alerts.java` | 47 | 单槽 HUD 通知 | 低 |
| `client/LootrCompat.java` | 161 | 记录开过的 Lootr 容器（按存档） | 低 |
| `client/BiomeNames.java` | 97 | 原版群系中文名映射 | 无 |
| `client/BiomeTracker.java` | 189 | 到过群系与坐标（按存档隔离） | 低 |
| `client/StructureTracker.java` | 100 | 结构「到过」标记 | 低 |
| `client/WaypointStore.java` | 131 | 多路点存储 | 低 |
| `client/TradeCache.java` | 220 | 村民交易缓存（只存物品 ID） | 低 |
| `client/AutoLoot.java` | 63 | 打开容器后分帧 shift-click 全部槽位 | 低 |

### GUI

| 文件 | 行数 | 职责 | 难度 |
| --- | --- | --- | --- |
| `gui/FinderScreen.java` | 1273 | 主界面：搜索/生物/列表三页签、预览、多选、收藏、颜色、总览入口 | **高** |
| `gui/SettingsScreen.java` | 810 | 设置：分组、搜索、分组重置、数值框、快捷键、子页面入口 | 中 |
| `gui/BlockOverviewScreen.java` | 582 | 方块总览：搜索、排序、过滤、半径、勾选批量加黑名单、模组统计 | 高 |
| `gui/BlacklistScreen.java` | 245 | 黑名单增删、多选、全选、批量删除 | 低 |
| `gui/InstanceListScreen.java` | 576 | 实体实例列表 + 占比统计 + 追踪 + 滚动条 | 中 |
| `gui/WaypointScreen.java` | 362 | 路点：添加/追踪/改名/删除/滚动条（窄窗两行头部） | 低 |
| `gui/PresetScreen.java` | 365 | 预设管理与剪贴板导入导出 | 低 |
| `gui/TradeOffersScreen.java` | 245 | 按村民分组的交易记录 | 低 |
| `gui/BiomeScreen.java` | 256 | 全部群系（中文名/滚动条/到过标记） | 低 |
| `gui/BiomeDetailScreen.java` | 200 | 单群系：可生成生物、到过坐标、设为路点 | 低 |
| `gui/StructureScreen.java` | 270 | 客户端可见结构列表 + 数据表 | 低 |
| `gui/InfoScreen.java` | 188 | 数据表页（滚动、复制） | 低 |
| `gui/InfoProvider.java` | 584 | 数据表内容（注册表、配方、世界生成、属性） | 中 |
| `gui/HudLayoutScreen.java` | 164 | 拖动 HUD 示例框设置偏移 + 缩放 | 低 |
| `gui/ColorPickerScreen.java` | 112 | 24 色 + 自动 | 低 |
| `gui/EntityPreview.java` | 145 | GUI 内实体模型 / 刷怪蛋 | 中 |
| `gui/AccessoryScreen.java` | 846 | 饰品优化界面：属性搜索/目标/逐槽对比/候选排名/排序/加槽位分支/快照入口 | 中 |
| `gui/AccessoryDisableScreen.java` | 180 | 饰品禁用列表（全 Curios、搜索、全解禁） | 低 |
| `gui/SnapshotScreen.java` | 260 | 快照列表：增删改查、搜索/排序、复制 ID、数量显示 | 低 |
| `client/accessory/AccessoryOptimizer.java` | 800 | Curios 适配 + 属性评分 + 逐槽方案（槽位锁/槽位固定/多件判定） | **高** |
| `client/accessory/AccessoryHighlights.java` | 300 | Curios 界面绿框/虚影；绘制列表缓存、按坐标去重 | 中 |
| `client/accessory/SnapshotStore.java` | 320 | 背包/容器/已装备抓取；一 ID 一条 + 数量；NBT 持久化 | 中 |
'| `client/accessory/PlanMath.java` | 60 | 纯属性运算（平加/基础%/总值%），可单测 | 低 |
| `guide/GuideIndex.java` | 190 | 异步索引 Patchouli/GuideME 文本，按物品查一句 | 中 |
'| `guide/GuideText.java` | 110 | 纯文本：清洗宏、拆句、匹配打分 | 低 |
| `starmap/StarGraph.java` | 190 | 客户端可见数据图：物品/属性/边，径向布局 | 中 |
| `starmap/StarMapScreen.java` | 320 | 星图界面：缩放/拖拽/搜索/Inspector/草稿 | 中 |''
| `gui/SettingSlider.java` | 81 | 数值滑条 | 低 |

### 测试

| 文件 | 用例 |
| --- | --- |
| `CountLedgerTest` | 9 |
| `LangConsistencyTest` | 2 |
| `PinyinTest` | 6 |
| `NearestSelectorTest` | 6 |
| `TextMatchTest` | 11 |
'| `PlanMathTest` | 7 |
| `GuideTextTest` | 7 |'
| **合计** | **48** |

---

## 2. 构建与测试

'```groovy
repositories {
    maven { url = "https://maven.theillusivec4.top/" }   // Curios API
}

dependencies {
    minecraft "net.minecraftforge:forge:${minecraft_version}-${forge_version}"
    compileOnly "top.theillusivec4.curios:curios-forge:5.14.1+1.20.1"
    testImplementation 'org.junit.jupiter:junit-jupiter:5.10.2'
}
test { useJUnitPlatform() }
```

- Curios 只用于编译，**不要**打进 jar、不要写成 `implementation`；运行时用 `ModList.get().isLoaded("curios")` 判断。
- `mods.toml` 里 Curios 写成 `mandatory=false`（可选依赖）；**不要**用 NeoForge 的 `type="optional"`，Forge 47 会报 `Missing required field mandatory`。

- JDK 17；`gradle.properties`：`org.gradle.vfs.watch=false`（Windows 文件监视会崩，别删）。
- `mod_version` 改完记得同步 `README.md` 的 CHANGELOG，并把新 jar 复制到 `dist/`、删旧 jar。
- 单测**不加载 MC 类**，只覆盖 `TextMatch` / `NearestSelector` / `Pinyin` / `CountLedger` / 语言表一致性；
  新写的纯逻辑尽量沿用 `CountLedger` 的模式，才能继续在无游戏环境跑测试。
- `Pinyin` 从 `assets/blockfinder/pinyin.txt` 读表，测试运行时要包含 `build/resources/main`（`gradlew test` 默认满足）。
- `LangConsistencyTest` 用相对路径 `src/main/resources/assets/blockfinder/lang/*.json`，
  要求工作目录是项目根；换构建系统后要么保留该布局，要么改测试里的路径解析。

---

## 3. 按键与事件

### 按键（`KeyBinds.java`）

| 键 | 常量 | 作用 |
| --- | --- | --- |
| H | `OPEN_SCREEN` | 打开主界面 |
| J | `TOGGLE_HIGHLIGHTS` | 开关高亮 |
| K | `QUICK_ADD` | 快速添加准星目标 |
| O | `LOOK_AT_TRACKED` | 锁定/追踪最近的生物（统一入口） |
| Y | `TOGGLE_TRACK_MODE` | 切换「按住跟随 / 固定锁定」 |
| P | `STOP_TRACK` | 停止追踪 |
| L | `AUTO_LOOT` | 自动拾取（打开容器时） |
| G | `CAPTURE_STORAGE` | 抓取当前存储界面物品（饰品快照） |
| U | `OPEN_ACCESSORY` | 直接打开饰品优化界面 |
| F9 | `REFRESH_RENDER` | 重建高亮渲染缓存 |

B 已移除；G 现在用于抓取存储界面物品（饰品快照），不要按旧文档当“打开界面”用。

### 事件（`ClientEvents.java`）

| 事件 | 1.20.1 写法 | 迁移注意 |
| --- | --- | --- |
| 客户端 tick | `TickEvent.ClientTickEvent` + `event.phase` | 1.20.5+ 拆成 `ClientTickEvent.Pre/Post` |
| 渲染帧 | `TickEvent.RenderTickEvent` + `phase` | 同理拆分 |
| HUD | `RenderGuiEvent.Post` → `event.getGuiGraphics()` | 1.21 仍是 `GuiGraphics` |
| 屏幕渲染 | `ScreenEvent.Render.Post`（`getGuiGraphics/getMouseX/getMouseY`） | NeoForge 同名；Fabric 用 `ScreenEvents.afterRender` |
| 屏幕点击 | `ScreenEvent.MouseButtonPressed.Pre` → `setCanceled(true)` | Fabric 用 `ScreenEvents.beforeRender`/自定义 |
| 键盘 | `InputEvent.Key` + `KeyBinds.consumeClick()` | 也可用 tick 轮询，兼容性更好 |
| 右/左键方块 | `PlayerInteractEvent.RightClickBlock` / `LeftClickBlock` | 1.21 事件签名有变 |
| 实体交互 | `PlayerInteractEvent.EntityInteract` | 同上 |
| 方块遮挡 | `RenderBlockScreenEffectEvent` | 用于关闭方块屏幕覆盖 |

`ClientSetup` 用 `RegisterKeyMappingsEvent`（mod bus、`Dist.CLIENT`）；Fabric 对应 `KeyBindingHelper`。

---

## 4. 核心机制（移植时最容易漏）

1. **区块增量扫描**：按 section（16³）遍历，先用 palette `maybeHas` 粗筛，再逐方块匹配；时间片约 4ms/tick，
   可配置「自适应扫描」。
2. **环形扫描**（`ringScan`，默认开）：从玩家所在区块向外一圈圈扩，进度按「已覆盖区块」算，
   不是按固定半径算；关掉后退化为按半径扫描。
3. **计数账本**（`CountLedger`）：每个区块的命中数单独记账，区块被卸载/重扫时用 `updateChunk/dropChunk` 修正，
   搬动计数逻辑时不要退回「全局 totalFound 加减」，那是 v1.44 的 bug 源头。
   账本对超出上限（8192 区块）的部分用 `baseline` 兜底。
4. **累计 vs 当前范围**：`countCurrentArea` 关闭时是累计计数（走过的地方都算），打开后只统计当前扫描半径。
   两种模式共用账本，切换不需要重扫。
5. **最近 N / 每类最近**：`limitHits` 必须用 `effectiveLimit()`（`nearestOnly` 时取 `nearestCount`），
   不要用 `maxHighlights`，否则「仅最近 N 个」会失效。
6. **黑名单**（`SearchManager.excluded` + `BlockCensus.excluded`）：命中黑名单的方块不扫描、不计数、不高亮；
   整个 section 的 palette 只有空气+黑名单时整段跳过，这是速度收益的来源。
7. **总览扫描**（`BlockCensus`）：只在总览界面打开时运行，4ms/tick；独立半径（默认 8）；
   `skipSoft` 跳过液体/树叶/植物；统计栏可按数量或种类数排序；关闭界面必须 `stop()`。
8. **HUD**：真实宽高记录在 `lastHudWidth/lastHudHeight` 供布局界面显示；`hudScale` 做钳制；
   `hudBackground` 画底板；HUD 文案要兼顾「搜索中/追踪中/路点」三种状态。
9. **追踪**（`EntityTracker`）：`track()` = 手动（防御模式不再抢目标），`trackAuto()` = 自动可切换；
   防御=自动改锁最近、追杀=固定到死亡；**只有死亡/移除才算丢失**，不要加距离阈值（v1.79 已移除 96 格限制）；
   准心平滑在 `RenderTickEvent` 里做，目标眼位用 `getEyePosition(partialTick)`。
10. **路点追踪**复用实体追踪：`trackWaypoint(...)`，`setTarget` 会清空 waypoint 字段，别只改一半。
11. **i18n**：源码里的中文就是 lang key，`Tr.get("中文")` → `I18n.get`。
    中文靠 `zh_cn.json` 里的**同文映射**，英文靠 `en_us.json`；缺 zh 条目会回退英文（表现为「中文界面变英文」）。
    `LangConsistencyTest` 会检查 en 的每个 key 在 zh 里存在，新增文案必须两边都加。
    **2.8.1 修复过一份历史遗留**：lang 文件与部分源码里的 key 是 GBK 乱码（`鏂瑰潡`），
    现已按 GBK→UTF-8 反向修复；`tools/sync-lang.py` 可重新扫描 `Tr.get` 并重建两份 lang 文件。
    移植时优先复用这两份文件，不要从旧版复制。
12. **拼音搜索**：`Pinyin` 读离线表，`TextMatch.partialPinyin` 做前缀匹配；表缺失时静默降级为普通搜索。
13. **持久化文件**（全部在 `config/`，按存档隔离的会带世界 key）：
    - `blockfinder.json`（配置）
    - `blockfinder-waypoints.json`
    - `blockfinder-trades.json`
    - `blockfinder-biomes-v2.json`
    - `blockfinder-structures.json`
    - `blockfinder-lootr.json`
    - `blockfinder-slot-items.txt`（加槽位名单导出）
    - `blockfinder-snapshot.nbt`（饰品快照 + 数量，跨存档共享）

---

## 5. 版本 / 加载器对照

### 1.20.1 → 1.20.2 / 1.20.5 / 1.20.6 / 1.21

| 变化 | 影响文件 | 处理 |
| --- | --- | --- |
| `ItemStack` NBT → `DataComponents`（1.20.5+） | `TradeCache`、`InfoProvider` | 交易缓存只存物品 ID，影响小；但旧存档 JSON 里的 NBT 字段要忽略 |
| `TickEvent` 拆 Pre/Post（1.20.5+） | `ClientEvents` | 改两个监听方法，逻辑不变 |
| `RenderType.create` 移除 / 渲染管线重写（1.21.2+） | `HighlightRenderer` | 自定义 RenderType 要改用新的 `RenderType` 注册/`RenderPipeline`；粗线带逻辑可保留 |
| `Frustum` 构造与 `Matrix4f` 传递方式变化（1.20.5+） | `HighlightRenderer` | 视锥裁剪改为新构造；不确定时先关裁剪保正确 |
| `BufferBuilder`/`Tesselator` API 变化 | `HighlightRenderer` | 1.20.5+ 顶点写入 API 变动，按版本重写绘制缓冲 |
| `BuiltInRegistries` 仍可用 | `InfoProvider`、`BlockCensus`、`BlockFilter` | 1.21 仍在，注意个别注册表改名 |
| `Attribute` 描述 id / `RangedAttribute` 调整 | `InfoProvider` | 属性表用「未知」兜底 |
| `ScreenEvent` 仍是 `getGuiGraphics()` | 各 Screen | 1.21 保持一致 |
| `AbstractContainerScreen.getGuiLeft/getGuiTop` | `ClientEvents`（背包换行按钮） | 用真实坐标才能跟随配方书偏移；不要退回窗口居中估算 |
| Curios 版本（1.21+ 为 9.x/10.x） | `AccessoryOptimizer`、`AccessoryHighlights`、`SnapshotStore` | 槽位/API 大体一致，但 `getCuriosInventory` 的返回类型与 `SlotContext` 构造可能变化；先只编 `available()` 分支，再逐个修编译错误 |

### Forge → NeoForge

- 包名 `net.minecraftforge.*` → `net.neoforged.*`，事件基类/总线 API 改名。
- `clientSideOnly=true` 不再适用，改用 `displayTest = "IGNORE_SERVER_VERSION"`（或 `NONE`）+ 客户端类隔离。
- `RegisterKeyMappingsEvent` 仍在 mod bus；`ScreenEvent.MouseButtonPressed.Pre` 仍可 `setCanceled`。
- 配置文件路径仍可用 `FMLPaths.CONFIGDIR`（包名变化）。
- `TickEvent.ClientTickEvent` 已是 Pre/Post 结构。

### Forge → Fabric

- 没有 Forge 事件：tick 用 `ClientTickEvents`，HUD 用 `HudRenderCallback`，屏幕用 `ScreenEvents`，
  世界渲染用 `WorldRenderEvents`，按键用 `KeyBindingHelper`。
- 配置路径换成 `FabricLoader.getInstance().getConfigDir()`。
- `clientSideOnly` 改为 client entrypoint（`fabric.mod.json` 的 `client` 段），服务端不会加载。
- `BuiltInRegistries` 改为 `Registries`（Yarn 映射命名不同，需整体替换）。
- 渲染层差异最大：RenderType/Shader 在 Fabric 侧是原版 API，但 1.21 的管线改动同样适用。
- 需要 `fabric-api` 作为依赖（Forge 版没有）。

---

## 6. 移植步骤清单

1. 改 `build.gradle` / `gradle.properties` 到目标版本与加载器，先保证空项目能 `build`。
2. 改 `mods.toml` / `fabric.mod.json`：mod id、版本、`clientSideOnly`/entrypoint。
3. 移植 `util` + `search` 纯逻辑（可先跑单测），确认 34 个用例通过。
4. 移植 `ClientSetup` + `KeyBinds`，确认 8 个按键能注册、无冲突。
5. 移植 `ClientEvents` 的事件绑定（tick/HUD/屏幕/交互），先只保留空实现。
6. 移植 `HighlightRenderer`（最后做，工作量最大）：先填充框，再线框，再粗线带，最后标签/追踪箭头。
7. 移植 GUI：`FinderScreen` → `SettingsScreen` → 子页面；注意 `GuiGraphics` 的 `drawString/fill/renderItem/renderTooltip/enableScissor` 在目标版本是否变化。
8. 移植 `BlockOverviewScreen` / `BlacklistScreen` / 数据表（`InfoProvider`）。
9. 加 lang：`zh_cn.json` 同文映射 + `en_us.json`，跑 `LangConsistencyTest`。
10. 冒烟测试：
    - H 打开界面、搜索方块、高亮出现
    - J 开关高亮、F9 重建、K 快速添加、O 追踪、Y 切模式、P 停止
    - 路点添加/追踪/删除、HUD 布局拖动
    - 总览扫描、勾选加黑名单、黑名单批量删除
    - 实例页锁定远处实体（>96 格不丢失）
    - 背包界面每行「↕」按钮（右侧/左侧、配方书打开时对齐）
    - 交易记录、群系/结构页、数据表滚动
11. 改 `mod_version`、更新 `README.md` CHANGELOG、复制 jar 到 `dist/`、删旧 jar。

---

## 7. 已知坑

1. **自定义 RenderType + `RenderSystem.disableDepthTest()`** 是透视高亮的核心；忘记恢复深度测试会污染后续渲染。
2. 粗线（`lineWidth>=1.5`）用四边形带模拟，不是 `GL_LINES`；1.21 渲染管线改动后要按新 API 重写缓冲。
3. `Frustum` 裁剪在 1.20.5+ 构造变化；不确定就先禁用裁剪，功能优先。
4. `EntityPreview` 用的实体渲染/模型 API 在 1.20.2 / 1.20.6 / 1.21 各改过一次，是移植时最先坏的文件。
5. 快速添加依赖 `minecraft.hitResult`，受原版交互距离（生存 4.5 格）限制，不是全图添加。
6. 世界生成表、群系生成表在多人服可能不同步，相关展示都有「未知」回退，别当必现。
7. 剪贴板在部分 Linux 环境可能为空，导入功能要容错。
8. `clientSideOnly=true` 之后服务端不加载模组；NeoForge 要改成 `displayTest`，Fabric 用 client entrypoint，否则会因加载客户端类而崩。
9. 交易/黑暗免疫都是**客户端视角**：交易只在你打开过该村民界面后才有；补货计时在服务端；黑暗免疫只影响本地显示。
10. 村民工作方块/床是服务端 POI，客户端拿不到（v1.20.0 已移除近似实现）。
11. 结构列表依赖客户端能读到结构注册表：单机走集成服务器，多人服可能为空，此时显示「未同步」。
12. 路点追踪复用 `EntityTracker`，`setTarget` 必须清空 waypoint 字段，否则防御模式/HUD 状态会错。
13. Lootr 的「是否开过」是服务端按玩家存的数据，客户端拿不到；本模组只在右键容器瞬间本地记一笔，安装前开过的不算。
14. 追踪实体是否可见受**服务端实体同步范围**限制；不要为了「跟丢」重新加距离阈值，客户端拿不到就是拿不到。
15. HUD 缩放/布局用真实宽高，改 HUD 排版后要同步 `lastHudWidth/lastHudHeight`，否则布局界面框会错位。
16. 总览扫描只在界面打开时跑，`onClose` 必须 `BlockCensus.stop()`，否则后台一直扫。
17. 黑名单同时作用于主扫描和总览；只改一处会出现「主界面不显示但总览还在统计」。
18. 配置新增字段必须在 `migrate`/加载时补默认值（null 防护），否则老配置文件会 NPE。
19. `LangConsistencyTest` 依赖相对路径，换构建系统要改路径或加跳过逻辑。
20. 单测不能引用 MC 类；新增纯逻辑请放在 `search/util` 并保持无 MC 依赖。
21. 物品图标用 `SearchIndex.icon()` 懒加载缓存，1.20.5+ 组件化后 `ItemStack` 相等性变化，缓存 key 仍用 registry id。
22. 背包换行按钮走 `ClickType.SWAP`（每列一次，9 次点击），不是移动物品；1.20.5+ 点击 API 不变，但容器 id 必须来自当前 `menu`。

---

## 8. 饰品优化（2.x，移植时注意）

1.75–1.77 的文本解析版已在 1.78 删除；1.80 用 Curios API 重做，2.x 又做了多轮修正，移植时以当前实现为准。

- 数据来源：`CuriosApi.getCuriosInventory(player)` → `ICuriosItemHandler.getCurios()`（槽位类型/数量/内容）；
  `CuriosApi.getItemStackSlots(stack, player)`（物品能放哪些槽）；`CuriosApi.getAttributeModifiers(SlotContext, UUID, stack)`。
- 加成解析：`Bonus` 分 `ADDITION` / `MULTIPLY_BASE` / `MULTIPLY_TOTAL`，百分比存「百分点」（×100 显示）。
- 方案：逐槽贪心；`usedIds` + `usedCount` 双重控制，**默认每个 ID 只用一次**（`accessoryAllowDuplicateIds=false`）；
  开启后按候选/快照数量允许重复。
- 锁定/固定：左☆ = 锁定槽位（保留当前），右☆ = 该槽固定推荐物；都按 `槽位#index` 存，不按物品 ID。
- 目标值：`PlanMath.maxValue` 以当前实际值为锚点，先撤掉当前件（总值% → 基础% → 平加），再装推荐件，
  最后按 `RangedAttribute` 上下限钳制；没有 `RangedAttribute` 的属性不做钳制。
- 推荐限制：候选必须严格优于当前（`key2 > currentKey`）才推荐；空槽不扣当前值，避免理论最大变负。
- 加槽位：tooltip 文本（宽松匹配数字/槽名）+ Curios `SlotAttribute`；已装备的扩槽饰品不重复计入槽位。
- 快照：`SnapshotStore` 抓背包/容器/已装备；**一个注册名一条记录 + `COUNTS` 数量**，NBT 持久化；
  `captureInventory` 每 2 秒自动跑，`capture(screen)` 另有浅层反射扫描（RS/AE2 自定义网格）。
- 高亮：`AccessoryHighlights` 在 `ScreenEvent.Render.Post` 画；绘制列表按「界面 + 页 + 方案版本 + 装备签名」缓存，
  同坐标去重；虚影只画空槽，整段设置一次 shader 颜色并 `finally` 恢复。
- 兼容：Curios 缺失时 `available()` 返回 false，界面提示未安装，不影响其他功能。
  所有引用 Curios 类型的类（`AccessoryOptimizer`/`AccessoryHighlights`）都必须在 `available()` 为真后调用。
- 已知限制：条件/触发型加成只做 tooltip 标注（`※`），不参与计算；同一 ID 的多件库存默认仍只算一次；
  「全部」模式首次计算可能卡顿（遍历全部注册物品并查 Curios 槽位）。
- `inventorySwapButtons` 的旧版本（左侧/右侧切换）已合并为配置项 `inventorySwapLeft`，移植时保留一个字段即可。

---

## 9. 版本记录

| 版本 | 移植相关变化 |
| --- | --- |
| 2.8.1 | 修复 lang/源码里的 GBK 乱码 key，按 637 条 `Tr.get` 重建 en_us/zh_cn |
| 2.8.0 | 「允许同 ID 饰品占多个槽」设置，默认关闭（每个 ID 只用一次） |
| 2.7.x | 快照一 ID 一条 + 数量、NBT 持久化；tooltip 缓存；高亮重复渲染修复；渲染列表缓存 |
| 2.6.x | 目标值计算抽成 `PlanMath`（+7 单测）；逐槽差值、排序、条件标注 |
| 2.5.x | 快照列表（增删改查）、G 抓取改为 `InputEvent.Key`、背包自动抓取 |
| 2.4.x | 加槽位识别（tooltip + `SlotAttribute`）、`curio` 通用槽、槽位计数去重 |
| 2.3.x | 目标值线性增量与 V2 槽位索引回退 |
| 1.80.1 | 修复可选依赖写法：`mandatory=false`（Forge 1.20.1 不支持 `type="optional"`） |
| 1.80.0 | 饰品优化按 Curios API + 属性系统重做（只读、可选依赖、逐槽对比） |
| 1.79.0 | 移除 96 格追踪丢失阈值；黑名单/总览/背包换行按钮已稳定 |
| 1.78.0 | 删除饰品优化相关文件与配置（不要从旧版恢复） |
| 1.71–1.72 | 总览批量黑名单、勾选框 |
| 1.66–1.69 | HUD 真实尺寸、路点滚动条、总览独立半径/过滤/搜索 |
| 1.44 | 计数改为 `CountLedger`（修 HUD 计数回落 0） |
| 1.20.0 | 移除村民 POI 近似 |

---

## 10. 移植前自检

1. `gradle.properties` 的 `mod_version` 已更新；`build/libs` 只保留目标版本。
2. `./gradlew test`：应为 **48** 个用例全过（新增文案后 `LangConsistencyTest` 会先失败）。
3. 语言文件：`en_us.json` / `zh_cn.json` 的 key 必须一致；改文案后跑 `tools/sync-lang.py` 重新生成。
4. Curios 仍是 `compileOnly` + `mandatory=false`；所有 Curios 调用都在 `AccessoryOptimizer.available()` 之后。
5. 新增配置字段写在 `BlockFinderConfig` 的 public 字段上（`copyFrom` 靠反射复制）。
6. 快照/导出文件路径都在 `config/`：`blockfinder-snapshot.nbt`、`blockfinder-slot-items.txt`。
7. 渲染相关（`HighlightRenderer`、`AccessoryHighlights`）先保证低版本能编译，再逐项恢复效果。
8. 移植后至少验证：进世界、搜索、高亮、打开 Curios、抓取快照、方案计算、切换语言。
