# 在命令行转换资源包

## 1. 获取 CLI

从 [GitHub Releases](https://github.com/Dainsleif233/ViaResourcePack/releases) 下载文件名含 `-cli-` 的 JAR。
如果从源码构建，用 JDK 25 在仓库根目录执行 `./gradlew :cli:jar`（Windows：`.\gradlew.bat :cli:jar`），
在 `cli/build/libs/` 找到产物。

把 JAR 放到工作目录，重命名为 `ViaResourcePack-cli.jar`，或在命令中用它的实际文件名。
运行只需要这个 JAR 和 Java 8 或更高版本，不需要安装 Minecraft、Fabric，也不用另加 API JAR。

## 2. 查看并转换资源包

在 JAR 所在目录打开终端。假设待转换的包叫 `old-pack.zip`：

```sh
java -jar ViaResourcePack-cli.jar inspect old-pack.zip
java -jar ViaResourcePack-cli.jar convert old-pack.zip new-pack.zip
```

第一条只检查，不改文件。看到 `upgradable: true` 后，可以执行第二条。第二条默认升级到工具支持的最新格式，
把结果写到 `new-pack.zip`，不改源包，也不覆盖已有输出。输入是目录时，默认输出也是目录。
路径包含空格时，用双引号括起来。

## 3. 按需指定选项

```sh
# 查工具支持哪些目标格式
java -jar ViaResourcePack-cli.jar targets

# 转到资源包格式 34，而不是最新格式（要求源格式比 34 更旧）
java -jar ViaResourcePack-cli.jar convert old-pack.zip new-pack.zip --target 34

# 把 ZIP 转成目录
java -jar ViaResourcePack-cli.jar convert old-pack.zip new-pack-dir --output-kind directory

# 输出不压缩的 ZIP（0）或最高等级压缩的 ZIP（9）
java -jar ViaResourcePack-cli.jar convert old-pack.zip new-pack.zip --compression-level 0
java -jar ViaResourcePack-cli.jar convert old-pack.zip new-pack.zip --compression-level 9

# 用 JSON 查看源包信息，便于脚本读取
java -jar ViaResourcePack-cli.jar inspect old-pack.zip --json
```

- `--target` 填的是**资源包格式号**，不是 Minecraft 版本号。支持整数或带小版本号的格式，例如 `34`、`97.1`。
  `inspect` 也可以带 `--target`，提前检查能否升到该格式。
- `--output-kind zip` 输出 ZIP，`--output-kind directory`（或 `dir`）输出目录。文件名后缀不决定输出形态。
- `--compression-level` 设置输出 ZIP 的压缩等级：`0` 为不压缩（`STORED`），`1`–`9` 为 DEFLATE 等级，
  `-1` 为默认等级（缺省值）。该设置只控制新建 ZIP，与 ZIP 输入原有的压缩方式无关；输出目录时不生效。
- 输出已存在时，确认不需要旧内容再加 `--overwrite`。它会整体替换输出，不会合并。输出路径不能与源相同，
  也不能和源互相包含。
- `--json` 可用于 `inspect`、`convert`、`targets` 和 `version`。

```sh
java -jar ViaResourcePack-cli.jar version
java -jar ViaResourcePack-cli.jar --help
java -jar ViaResourcePack-cli.jar help convert
```

## 命令速查

把下表里的命令接在 `java -jar ViaResourcePack-cli.jar` 后面。

| 命令 | 作用 |
|---|---|
| `inspect <source> [--target <format>] [--json]` | 识别源包，判断能否升级；不修改文件。 |
| `convert <source> <output> [--target <format>] [--output-kind <kind>] [--compression-level <level>] [--overwrite] [--json]` | 转换并写出产物。 |
| `targets [--json]` | 列出支持的目标格式。 |
| `version [--json]`、`--version`、`-V` | 显示工具版本；`--json` 只跟在 `version` 后。 |
| `--help`、`-h`、`help [命令]`、`<命令> --help` | 显示帮助；不带参数也会显示通用帮助。 |

带值选项也可写成 `--target=34`，开关不带值。同一个选项不能重复。若路径以 `-` 开头，
可在位置参数前加 `--` 停止解析选项。

## 脚本接入

成功报告写到标准输出（stdout），错误写到标准错误（stderr）。`--json` 输出单行 JSON；只要它出现在
`--` 之前，命令写错时也会返回 JSON 错误。

| 退出码 | 含义 |
|---|---|
| `0` | 命令成功。`inspect` 查到无法识别的包时也返回 `0`，要看报告中的 `recognized`。 |
| `1` | 读取、转换或运行失败，如 `INVALID_SOURCE`、`OUTPUT_EXISTS`。 |
| `2` | 用法错误，如缺参数、未知选项。 |

| 命令 | JSON 字段 |
|---|---|
| `inspect` | `source`、`inputKind`、`recognized`、`legacyTexturePack`、`format`、`target`、`upgradable`。未识别时 `format` 为 `"unknown"`。 |
| `convert` | `source`、`output`、`outputKind`、`sourceFormat`、`targetFormat`、`filesChanged`、`changedFiles`、`warnings`。 |
| `targets` | `latest`（最高目标格式）和 `targets`（升序格式列表）。 |
| `version` | `version`；无法读取版本时为 `"unknown"`。 |

格式号都是字符串，输入/输出形态为 `"ZIP"` 或 `"DIRECTORY"`。`recognized`、`legacyTexturePack` 和
`upgradable` 是布尔值。`filesChanged` 是整数，等于 `changedFiles` 的长度；列表按路径排序，包含新增、
修改和删除的文件。`warnings` 是字符串数组；转换成功时即使有警告，退出码仍为 `0`。

JSON 错误包含 `error.code` 与 `error.message`。`USAGE` 表示用法错误，`INTERNAL` 表示未预期的运行错误；
其他错误码见 [API 错误分类](API.md#错误分类)。

## 从源码运行与测试

```sh
./gradlew :cli:run --args="inspect old-pack.zip"
./gradlew :cli:test
```

如果目标是从 Java 程序中调用转换功能，而不是启动命令行进程，请看 [API 接入指南](API.md)。
