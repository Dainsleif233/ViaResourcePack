# AGENTS.md

本文件面向在仓库中工作的编码代理：先核对这些约束，再修改代码、验证和提交。
设计细节与拦截点指纹以 [docs/DESIGN.md](docs/DESIGN.md) 为准，本文只收录「改代码时必须知道」的东西。

## 项目是什么

Fabric 客户端模组：只把符合条件的旧资源包升级到当前客户端格式。
支持 **MC 1.14.4 – 26.4.1**，单个 universal jar 通用，**不依赖 Fabric API**（只用
fabric-loader + minecraft + mixin）。纯转换引擎位于独立 Gradle 子项目 `:core`，公开转换 API 位于
独立 Gradle 子项目 `:api`（依赖 `:core`），命令行工具位于独立 Gradle 子项目 `:cli`（依赖 `:api`），
根项目只保留 Fabric 引导、游戏内运行期整合与 universal 打包。

**核心设计目的**：**让能在旧版运行的资源包正常运行在新版**。
资源包之所以需要升级，是因为它是为某个历史旧版本合法设计的。模组的一切迁移机制、路径映射、贴图切片与数据转换，其唯一目的都是让旧版合法资源包在新版客户端上达到等价、正确的视觉与功能呈现。任何关于兼容边界、规则或红线的判定，都必须建立在服务于这一根本目的的基础上，绝不能脱离实际使用场景、本末倒置。

包名 `top.syshub.viarp`，作者 Dainsleif，GPL-3.0-or-later。

## 构建环境

- 始终使用仓库自带的 Gradle wrapper（下文命令以 `./gradlew` 表示；Windows 下是
  `.\gradlew.bat`），不要依赖机器上全局安装的 gradle。
- **需要 JDK 25**：构建脚本在 core、api 与 cli 上用 `-source 8 -target 8`（而不是
  `--release 8`）产出 Java 8 字节码，见红线 2。让 Gradle 运行在 JDK 25 上即可，具体
  JDK 安装位置由各开发环境自行配置。
- Gradle wrapper 与 Loom 版本（`loomVersion`）、依赖/游戏资源的镜像（maven、assets、
  version manifest）都集中在 `gradle.properties` 与 `settings.gradle.kts` 里，与仓库
  一起分发，无需每台机器单独配置。

## 构建 / 测试 / 校验命令

| 命令                              | 作用                                                                                |
|-----------------------------------|-------------------------------------------------------------------------------------|
| `./gradlew build`                 | core + api + cli + 全部适配器 + universal jar                                   |
| `./gradlew universal`             | 只打包 universal jar                                                                |
| `./gradlew universal verifyUniversalJar` | 重新打包再校验 9 个嵌套 JAR、清单及每族 3 个 mixin（单独验包不重建） |
| `./gradlew checkArchitecture`     | 扫描 `:core`、`:api` 与 `:cli` 常量池，禁止 `net/minecraft/`、`com/mojang/`、`net/fabricmc/` 引用        |
| `./gradlew validateAdapterMatrix` | `adapters.toml` ↔ 磁盘一致性 + 模拟 Loader 选适配器                                 |
| `./gradlew test`                 | 根项目（Fabric 整合）、`:core`、`:api` 与 `:cli` 全部单元测试 |

产物：`build/libs/ViaResourcePack-<version>.jar`（交付物，core + 模组整合 + 9 个嵌套 jar）、
`core/build/libs/ViaResourcePack-core-<version>.jar`（纯转换核心，不依赖 Fabric/Minecraft）、
`api/build/libs/ViaResourcePack-api-<version>.jar`（纯 Java 公开 API，依赖 core）、
`cli/build/libs/ViaResourcePack-cli-<version>.jar`（独立可执行命令行工具，内含 api 与 core）与
`build/libs/ViaResourcePack-mod-<version>.jar`（根项目的中间产物，打包 universal 时并入 core）。

## 仓库结构

```
core/src/main/java/top/syshub/viarp/  独立纯 Java 转换核心（Java 8 字节码，不引 Fabric/Minecraft）
  ViaRpLog.java  反射日志门面（slf4j → log4j → 控制台）
  convert/ ResourcePackUpgrader、PackInput、PackFormatHistory、UpgradeWorkspace、UpgradePng、MigrationTables
           以及各代迁移规则子包 legacy/、classic/、intermediate/、modern/
  io/      PathIo、ZipTool（可复现 zip：条目排序 + 时间戳 0）
  json/    自带 JSON 读写（core 不用 gson，避免 2.8.0–2.14.0 的 API 差异）
  pack/    PackFormat、PackFormatRange、pack.mcmeta 解析（PackMetadata）
core/src/main/resources/viarp/migrations/  纯转换核心读取的迁移映射表（TSV/TXT）
api/src/main/java/top/syshub/viarp/api/  公开纯转换 API（Java 8 字节码，仅依赖 :core + JDK）
  ViaResourcePack.java  稳定入口；请求、结果、识别结果与错误分类
cli/src/main/java/top/syshub/viarp/cli/  命令行工具（Java 8 字节码，仅依赖 :api）
  Main.java  inspect / convert / targets / version / help；文本与 --json 输出
src/main/java/top/syshub/viarp/  Fabric 模组外壳与运行期整合
  ViaRpClient.java  ClientModInitializer 入口；ViaRpPaths/ViaRpConfig/ViaRpVersion 为运行期环境
  cache/   内容缓存（ConversionCache、CacheEntryMeta、CacheKey）
  convert/ 游戏内调度（ConversionService、ConversionBatch）、PackPlaceholder 占位包、ServerPackShortcut 服务器包去重
  pack/    当前版本探测（GameVersion）、已启用的本地包（PackSelection）
adapters/
  mc/<版本>/       每个版本族的适配器子项目：一个 build.gradle.kts（apply loom + viarp.mc.adapter）
                   + 一张 fabric.mod.json/mixin 配置（由插件生成，不入库）
  shared/common/   ViaRpHooks 路径桥与 LocalPackReload 菜单生命周期桥
  shared/local/<hook>/   本地资源包拦截 mixin
  shared/server/<hook>/  服务器资源包拦截 mixin（1.14.4–1.20.2 族的下载去重注入也在这）
  shared/reloadHook/<hook>/  选包确认后发起重载的 mixin
gradle/
  adapters.toml    版本矩阵单一数据源（[[mc]] 表）
  libs.versions.toml  依赖版本目录
buildSrc/          Kotlin 构建插件（viarp.mc.adapter）与矩阵解析器（AdapterMatrix、Toml）
docs/DESIGN.md     设计文档：拦截点、矩阵、缓存、构建细节（改拦截点先改它）
refer/             gitignore 的参考资料（原版资源包加载调用链）
```

## 不可破坏的约束（红线）

1. **`core/`（`:core`）、`api/`（`:api`）与 `cli/`（`:cli`）保持纯 Java，不引用 Fabric 或 Minecraft**：禁止 `net/minecraft/`、
   `com/mojang/`、`net/fabricmc/`（`checkArchitecture` 扫描 `:core`、`:api` 与 `:cli` 常量池强制）。根项目
   `src/main/java/` 才是 Fabric 模组外壳，目前只有 `ViaRpClient`（`ClientModInitializer`）与
   `ViaRpPaths`（`FabricLoader.getGameDir()`）等运行期整合类接触 Fabric；纯转换逻辑只能放进 `:core`，
   对外稳定入口放在 `:api`，命令行入口放在 `:cli`。
2. **core、api 与 cli 必须产出 Java 8 字节码**：用 `-source 8 -target 8`，**不是** `--release 8`
   （后者限制平台 API，引用 MC 里的 record 时会报「找不到 java.lang.Record」）。
   写法上也保持 Java 8：不用 `var`、文本块、switch 表达式等新语法。
3. **保持原版读取器**：发现与下载 hook 只替换 File/Path/List<IdAndPath>，不包装
   `PackResources` / `Pack`。菜单 hook 只把保存后的重载交给后台准备桥，不拦截全局重载入口；
   启动 hook 只清理本模组有效转换缓存对应的旧不兼容标记，不增删已启用包或写原版配置。
4. **每个适配器恰好 3 个 mixin**（本地路径、服务器路径和选包确认），验包检查矩阵声明的精确类集合。
5. **mixin 源码只放在 `adapters/shared/{common,local/<hook>,server/<hook>,reloadHook/<hook>}`**，不在
   `adapters/mc/` 下复制；`fabric.mod.json` 与 `viarp-adapter-mc.mixins.json` 由
   `generateAdapterResources` 按矩阵生成，不要手写。
6. **版本矩阵单一数据源 `gradle/adapters.toml`**：`settings.gradle.kts` 的 include 列表和
   `buildSrc` 的 hook→mixin 映射都从它推导；绕开矩阵直接改这些会撞上
   `validateAdapterMatrix` 的校验。
7. **转换只向上**：按发行的 `PackFormat` 节点迁移，保留 major/minor，目标严格高于源声明上界。
   缓存键名以模组版本号为准（`ViaRpVersion.get()`），不同模组版本自动隔离缓存；改变产物、源视图或规则时随模组版本更新生效。
8. **默认只转换已启用的本地包**（`PackSelection` 读 `options.txt`）；保留原 ID 和顺序。
   未启用包只复用有效缓存，或给可识别且无根元数据的旧纹理包提供占位；更高格式保持原样。
9. **服务器包下载去重**（仅 1.14.4 – 1.20.2）：`ServerPackShortcut` + 三个注入点
   （redirect `Pattern.matcher`、redirect `File.exists`、inject `checkHash`）。
   两个 `@Redirect` 的目标是 JDK 方法，与映射表无关；已确认全区间各恰好一次且顺序稳定，
   **不要加 `ordinal`**。1.20.3+ 的原版已按内容哈希缓存，不需要这套。
10. **缓存与临时目录**：默认 `cache/`、`work/`、`stubs/` 都在 `resourcepacks/.viaresourcepack/`，
    不写根 `pack.mcmeta`；`config/viaresourcepack/` 只写配置。临时目录只在 `ViaRpPaths.prepare()` 清理一次，
    运行期不清，保护原版仍持有的占位包。
11. **不引入新依赖**：`:core`、`:api` 与 `:cli` 只用 JDK（主代码无任何外部依赖，CLI 测试依赖仅用于单测）；适配器编译期可见根项目与 `:core`，运行期只依赖
    fabric-loader / minecraft / mixin / mixinextras。不要给 core 加 slf4j 等硬依赖
    （1.14.4–1.16.5 运行时没有 slf4j-api，`ViaRpLog` 是反射门面）。
12. **只迁移旧包既有内容的定义变更，不管新版本新加内容**：迁移的职责严格限定为「旧资源包中已存在的内容，在新版本中的定义方式（路径、字段、Schema、贴图组织）发生变化时的等价适配」；新版本新增的特性、方块、物品、实体贴图、GUI 槽位或分段效果一律不猜测、不补齐、不伪造，交由游戏原版默认资源兜底。**判定基准始终以源版本的合法设计为准**：若某项内容在源版本规范中合法存在，新版本改变了其组织形式或尺寸规范（例如从大图切片、从旧版粗切 Sprite 到新版精切/自适应 Sprite），必须予以完整迁移适配，确保旧包在新版正常呈现。
13. **迁移变更的增删改挪处置原则（针对原版命名空间）**：处理新旧版本差异时，以下规则均针对**原版命名空间**（如 `minecraft:` 及客户端直接消费的原版内置 `realms:` 等），**其他自定义命名空间一般不用改**：
    - **增**：不处理，如果必要的话用默认值（不猜测、不补齐、不伪造新文件，交由原版默认资源或目标格式默认字段兜底）。
    - **删**：无消费者的资源删除（含伴随 `.mcmeta` 等），以免导致加载失败或形成冲突/遮蔽。
    - **改**：根据变化更改；如果无法改（如贴图直接变化〔如格式 14〕、无法迁移的着色器），就直接删除（含伴随 `.mcmeta` 等），以免导致加载失败，交由原版默认资源兜底。
    - **挪**：根据变化更改路径（若内容或引用同步变化则一并修改）；如果目标处已有文件，说明作者提前做了适配，把原来的删了就行（含伴随 `.mcmeta` 等），不得覆盖目标文件。
14. **所有迁移只考虑当前节点，不为未来版本做适配**：迁移按 `PackFormat` 节点逐级执行，每个节点只需确保在当前版本正确适配即可，**不需要为任何后续未来版本做预判或超前适配**（例如 `30 → 31` 就只考虑 `30 → 31` 本身，别去管 `35`、`36` 等未来版本会怎么样）；后续版本的变化由各自对应的节点负责。
15. **告警只在必要时出现**：迁移成功就保持安静，不要用告警代替迁移，更不要只告警了事。告警只用于「模组确实操作了资源包、且因不得已的原因（源缺失、目标冲突、信息不足等）没能完全完成迁移」的情况，并说明原因与保留了什么；能在不覆盖作者内容的前提下等价迁移的，必须真正迁移。完美迁移之后告警没有任何意义。

## 常见任务

### 新增 / 调整版本族
1. `gradle/adapters.toml` 加一条 `[[mc]]`（`version`/`covers`/`obfuscated`/`java`/
   `localHook`/`serverHook`/`reloadHook`）。
2. 建 `adapters/mc/<version>/build.gradle.kts`，内容照抄现有族（apply 对应的 Loom 插件 +
   `viarp.mc.adapter`；`obfuscated = false` 的族用普通 `fabric-loom`）。
3. 拦截点签名变化时，在对应 `adapters/shared/` 子目录新增实现，并在 `AdapterMatrix.kt`
   的对应映射中登记；复用签名相同的 hook，不复制适配器源码。
4. 跑 `./gradlew validateAdapterMatrix universal verifyUniversalJar`，
   同步更新 `docs/DESIGN.md` §2 与（如有）嵌套 jar 期望数。

### 增加迁移规则

从 [docs/DESIGN.md](docs/DESIGN.md#3-内置单向迁移) 的格式与证据入口核对首个改变结构的发行格式。
迁移只修改工作副本；在双端素材上核实路径、字段或图像变换，并**严格遵循红线 12–15**：
迁移规则写在 `core/src/main/java/top/syshub/viarp/convert/`，映射表放在 `core/src/main/resources/viarp/migrations/`。
- 只针对原版命名空间处理旧包既有内容的定义变更，绝不为新版本新增的机制/槽位/实体凭空合成或伪造新素材（必要时使用默认值）；其他自定义命名空间一般不用改。
- 无消费者的资源、挪动时目标处已存在的原文件，以及无法迁移的原版资源（如贴图直接变化、无法迁移的着色器）直接删除（无消费者或无法迁移而被删时记录告警/原因），以免导致加载失败。
- 每个节点只面向当前迁移版本完成适配（如 `30 → 31` 只管 `30 → 31`），不为 `35`、`36` 等未来版本做任何超前处理。

### 调整拦截点
先改 `docs/DESIGN.md` §1 的拦截点指纹表，用官方映射表 + intermediary v2 核对
`class_`/`method_` 与描述符，再做 mixin。混淆版本的注解里写 Mojang 名即可——Loom
`remapJar` 会重写成 intermediary 名，可用 `javap` 反编译适配器产物验证 `method_*` 值。

### 加单元测试
- 纯转换核心测试在 `core/src/test/java/top/syshub/viarp/`（JUnit Jupiter + AssertJ），覆盖
  `PackMetadata`、各代迁移规则与 `UpgradeWorkspace` 等，不依赖 Fabric/Minecraft。
- 公开 API 测试在 `api/src/test/java/top/syshub/viarp/api/`，覆盖识别、默认值、容器形态、覆盖策略与错误分类。
- 命令行工具测试在 `cli/src/test/java/top/syshub/viarp/cli/`（`MainTest`），覆盖命令、文本/JSON 输出、默认值、错误分类与退出码。
- Fabric 整合测试在 `src/test/java/top/syshub/viarp/`（配置、版本、缓存、选包、服务器包去重）。
- 注意 `ViaRpPaths.get()` 会调 `FabricLoader.getInstance()`，单测里不要触发它；
   设计上与路径有关的逻辑尽量做成可注入（如把 Path 传进构造函数）。

## 编码规范
- `.editorconfig` 强制：UTF-8、LF 行尾、Java/Kotlin 4 空格缩进、JSON 2 空格。
  Windows 上不要写成 CRLF；`.md` 保留行尾空白（表格对齐）。
- core 保持 Java 8 风格：显式类型、匿名类、单一抽象，与现有代码（`PathIo`、`UpgradeWorkspace`）
  一致；Java 8 允许的 lambda/Stream 可用，但别为「更现代」引入新语法。
- 日志用 `ViaRpLog`（占位符 `{}`），不直接 `System.out`/`System.err`。
- 注释以中文为主（与 README/DESIGN 一致），公共 API 的 Javadoc 写清「为什么」。

## 版本控制
- **没有明确指令不要 `git commit` / `git push`。**
- 「提交」只覆盖用户下达指令**当时已存在**的改动；该指令之后产生的新变动保持未提交状态，
  等待下一次明确指令，不要顺手提交。
- 提交信息规范：`<type>(<scope>): <中文摘要>`，scope 用英文模块名
  （`build`/`convert`/`cache`/`adapters`/`docs`/…），summary 用中文。
- 提交前先 `git log --oneline -20` 确认既有风格。
