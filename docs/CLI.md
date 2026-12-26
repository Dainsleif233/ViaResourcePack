# 命令行工具（CLI）

独立的 Gradle 子项目 `:cli`（`cli/`）在 `top.syshub.viarp.cli` 包中提供命令行入口，只调用 `:api`
的公开 API（`implementation(project(":api"))`），不直接接触 Fabric 或 Minecraft。它与 `:core`、
`:api` 一样产出 Java 8 字节码，主代码只依赖 JDK。

产物 `cli/build/libs/ViaResourcePack-cli-<version>.jar` 是独立可执行的 fat jar：内含 `:api` 与 `:core`
的类及迁移表，清单声明 `Main-Class: top.syshub.viarp.cli.Main` 与 `Implementation-Version`。

```bash
java -jar cli/build/libs/ViaResourcePack-cli-2.3.0.jar version
# ViaResourcePack 2.3.0
```

也可以用 Gradle 直接运行：

```bash
./gradlew :cli:run --args="inspect old-pack.zip"
```

CLI 不访问游戏目录、配置或缓存，只读写命令中给出的源路径与输出路径。源资源包始终只读，转换在系统临时
目录的私有工作树中完成（由 `:api` 执行）。

## 快速开始

```bash
# 查看支持的最高目标格式与全部官方目标格式
viarp targets
viarp targets --json

# 只读识别：默认以最高目标格式为参照
viarp inspect old-pack.zip
viarp inspect old-pack.zip --target 34 --json

# 转换：默认目标为最新格式，输出形态跟随输入，不覆盖已有输出
viarp convert old-pack.zip new-pack.zip
viarp convert old-pack.zip new-pack-dir --output-kind directory --target 104.0 --json
viarp convert old-pack.zip new-pack.zip --overwrite

# 查看版本与帮助
viarp version
viarp --version
viarp help convert
```

## 命令总览

| 命令 | 作用 |
|------|------|
| `viarp`、`viarp --help`、`viarp -h`、`viarp help` | 打印通用帮助（退出码 0）。 |
| `viarp help <command>`、`viarp <command> --help` | 打印单个命令的帮助。 |
| `viarp -V`、`viarp --version`、`viarp version [--json]` | 打印 ViaResourcePack 版本。 |
| `viarp targets [--json]` | 列出可接受的官方目标格式。 |
| `viarp inspect <source> [--target <format>] [--json]` | 只读识别源包格式与可升级性，不修改文件。 |
| `viarp convert <source> <output> [options]` | 把源包升级并写到新的输出路径。 |

### 参数规则

- 带值选项写作 `--name value` 或 `--name=value`；开关选项（`--json`、`--overwrite`、`--help`）不带值。
- 选项与位置参数的顺序任意；`-h` 是 `--help` 的简写。
- `--` 停止选项解析，其后的参数一律当作位置参数（用于以 `-` 开头的路径）。
- 未知选项、缺少值、给开关传值、同一选项重复出现、位置参数缺失或多余都属于用法错误（退出码 2）。
- `<format>` 接受 `<major>` 或 `<major>.<minor>`，例如 `34`、`104`、`104.0`；只允许数字。省略时默认
  `ViaResourcePack.latestTarget()`（当前为 `104.0`）。是否受支持由 `:api` 校验。
- `<kind>` 接受 `zip`、`directory` 或 `dir`（不区分大小写）。

## inspect

```text
Usage: viarp inspect <source> [--target <format>] [--json]
```

调用 `ViaResourcePack.inspect(Path)`（未给 `--target`）或 `ViaResourcePack.inspect(Path, PackFormat)`，
不修改源包。即使源包无法识别也正常返回报告（退出码 0），此时 `recognized` 为 `false`。

文本输出示例：

```text
source: C:\Users\DAINSL~1\AppData\Local\Temp\viarp-cli-demo
input_kind: DIRECTORY
recognized: true
legacy_texture_pack: false
format: 33
target: 104
upgradable: true
```

JSON 输出（`--json`）字段：

| 字段 | 类型 | 说明 |
|------|------|------|
| `source` | string | 源路径的字符串形式，即用户传入的路径经 `Path.toString()` 的结果。 |
| `inputKind` | string | `ZIP` 或 `DIRECTORY`。 |
| `recognized` | boolean | 是否识别为已知发行格式或旧纹理包。 |
| `legacyTexturePack` | boolean | 是否为旧纹理包（内部标记 0 / 0.1）。 |
| `format` | string | 识别到的格式；未识别为 `unknown`，否则为 `PackFormat.toString()`（如 `33`、`97.1`）。 |
| `target` | string | 本次判定的目标格式。 |
| `upgradable` | boolean | 是否可以升级到该目标。 |

## convert

```text
Usage: viarp convert <source> <output> [--target <format>]
                       [--output-kind <zip|directory>] [--overwrite] [--json]
```

| 选项 | 默认值 | 说明 |
|------|--------|------|
| `--target <format>` | `latestTarget()` | 目标格式；必须是受支持的官方格式。 |
| `--output-kind <kind>` | 跟随输入 | `zip` 或 `directory`（`dir` 同 `directory`）。 |
| `--overwrite` | 关闭 | 允许整体替换已存在的输出路径。 |
| `--json` | 关闭 | 输出单行 JSON 报告。 |

调用 `ViaResourcePack.convert(UpgradeRequest)`。输出路径不能等于源路径、不能位于源目录内部，也不能包含
源路径，否则返回 `INVALID_ARGUMENT`；未开启 `--overwrite` 且输出已存在时返回 `OUTPUT_EXISTS`。
文本输出示例：

```text
source: C:\Users\DAINSL~1\AppData\Local\Temp\viarp-cli-demo
output: C:\Users\DAINSL~1\AppData\Local\Temp\viarp-cli-out
output_kind: DIRECTORY
source_format: 33
target_format: 104
files_changed: 1
changed_files:
  - pack.mcmeta
warnings: 0
```

JSON 输出（`--json`）字段：

| 字段 | 类型 | 说明 |
|------|------|------|
| `source` | string | 源路径字符串。 |
| `output` | string | 输出路径字符串。 |
| `outputKind` | string | `ZIP` 或 `DIRECTORY`。 |
| `sourceFormat` | string | 源格式（旧纹理包为 `0` 或 `0.1`）。 |
| `targetFormat` | string | 目标格式。 |
| `filesChanged` | number | 改动文件数，恒等于 `changedFiles` 的长度。 |
| `changedFiles` | string[] | 字典序排序的相对路径，包含新增、内容变化和已删除的文件。 |
| `warnings` | string[] | 核心迁移报告原文；不写进输出资源包，也不通过日志打印。 |

成功转换始终退出 0；迁移中无法自动处理而需要人看的细节以 `warnings` 报告条数逐条列出（文本模式）或放进
JSON 数组，不管有没有警告不影响退出码。

## targets

```text
Usage: viarp targets [--json]
```

文本模式逐行打印 `latest: 104`、`targets: 111` 和每个目标格式；`--json` 输出：

```json
{"latest":"104","targets":["1","2","3","4","5","6","7","8","9","11"]}
```

（实际列表为全部 111 个官方目标格式，升序且不含内部旧纹理标记 0 / 0.1；上面只为展示截断。）
JSON 里 `latest` 与 `targets` 的每一项都是格式字符串，不是数字，因为存在 `97.1` 这类带 minor 的格式。

## version

```text
Usage: viarp version [--json]
```

文本输出 `ViaResourcePack <version>`（如 `ViaResourcePack 2.3.0`）；`--json` 输出
`{"version":"2.3.0"}`。版本号来自运行 JAR 清单的 `Implementation-Version`；清单缺失时打印
`ViaResourcePack unknown`。顶层 `-V` / `--version` 等价于 `viarp version`（文本输出）。

## 输出与错误约定

用户数据写标准输出（stdout），错误写标准错误（stderr）。成功时 stdout 是报告、stderr 为空；失败时 stdout
为空。

### 退出码

| 退出码 | 常量 | 含义 |
|--------|------|------|
| `0` | `Main.EXIT_OK` | 成功（包括 inspect 给出 `recognized: false` 的报告）。 |
| `1` | `Main.EXIT_FAILURE` | API / 转换错误（`UpgradeException`），或未预期的运行期异常（`INTERNAL`）。 |
| `2` | `Main.EXIT_USAGE` | 命令、选项或参数用法错误。 |

### 错误格式

文本模式：

```text
error: <message>
Run 'viarp help' for usage.
```

（上面两条只用于用法错误；API 错误只有一行 `error: <CODE>: <message>`，内部错误只有一行
`error: INTERNAL: <message>`。）

`--json` 模式（错误同样写到 stderr）：

```json
{"error":{"code":"INVALID_SOURCE","message":"Resource pack source does not exist: path"}}
```

| `error.code` | 含义 |
|---------------|------|
| `USAGE` | 命令行用法错误（退出码 2）。 |
| `INVALID_ARGUMENT`、`INVALID_SOURCE`、`UNRECOGNIZED_PACK`、`NO_UPGRADE_ROUTE`、`OUTPUT_EXISTS`、`CONVERSION_FAILED` | `top.syshub.viarp.api.ErrorCode` 的原名（退出码 1），含义见 [API.md](API.md#错误分类)。 |
| `INTERNAL` | 未预期的运行期异常（退出码 1）。 |

`--json` 只要出现在 `--` 之前（包括命令本身有语法错误、参数尚未解析成功的情况），错误就用 JSON 形式输出；
因此脚本可以在任何命令上加 `--json` 并始终按同一种格式解析 stderr。

## 构建与测试

```bash
./gradlew :cli:test
./gradlew :cli:jar
./gradlew :cli:run --args="version"
./gradlew test checkArchitecture
```

- `cli/build.gradle.kts` 使用 Gradle `application` 插件：`mainClass = top.syshub.viarp.cli.Main`，应用名
  `viarp`，版本号取 `gradle.properties` 的 `version`。
- `tasks.jar` 把 `runtimeClasspath`（仅 `:api` 及其传递依赖 `:core`）并入
  `cli/build/libs/ViaResourcePack-cli-<version>.jar`，排除依赖的 `META-INF/MANIFEST.MF`，重复条目
  取先出现者。纯 API 与核心仍可各自单独构建，不反向包含 CLI。
- 主代码编译为 Java 8 字节码（`-source 8 -target 8`）；测试在开发机上用 Java 17 编译运行。
- 根 `settings.gradle.kts` include 了 `cli`；根 `tasks.test` 依赖 `:cli:test`，根 `tasks.build` 依赖
  `:cli:build`；`checkArchitecture` 扫描 `:core`、`:api` 与 `:cli` 的常量池，三者都禁止出现
  `net/minecraft/`、`com/mojang/`、`net/fabricmc/`。universal 模组 JAR 不含 CLI 类。
- 测试位于 `cli/src/test/java/top/syshub/viarp/cli/MainTest.java`（16 个用例），覆盖：帮助与版本、
  targets 文本/JSON、目录与 ZIP 的 inspect、显式 target 与 `--target=104.0`、旧纹理包、未识别包仍退出 0、
  默认 convert 文本报告、convert 到 ZIP 的 JSON 报告（含 33→34 的告警文案与 changedFiles）、
  `--output-kind=directory`、`OUTPUT_EXISTS` 与 `--overwrite`、API 错误映射为退出码 1（含 `INVALID_ARGUMENT`
  路径重叠与 `UNRECOGNIZED_PACK`）、用法错误映射为退出码 2、JSON 错误、`--` 终止符、中文路径与 JSON 转义、
  已知/未知格式显示。
