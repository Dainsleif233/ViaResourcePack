# 在 Java 中转换资源包

API JAR 是给 Java 程序调用的库，不能用 `java -jar` 直接运行。只想在终端转换资源包，请用 [CLI](CLI.md)。

## 1. 获取并引入 JAR

在本仓库用 JDK 25 执行 `./gradlew :api:jar`（Windows 可用 `.\gradlew.bat :api:jar`）。
把 `api/build/libs/` 下生成的 `ViaResourcePack-api-<version>.jar` 复制到你项目的 `libs/`，
以下示例把这个副本命名为 `ViaResourcePack-api.jar`。新版 JAR 已包含转换引擎和迁移资源，
不需要另加 core、Fabric 或 Minecraft。**GitHub 上已发布的 2.4.0 附件仍是旧版拆包**，
要只用一个 JAR，请从包含合并改动的源码构建，不要直接用那个附件。

Gradle 项目在自己的依赖块中添加：

```kotlin
dependencies {
    implementation(files("libs/ViaResourcePack-api.jar"))
}
```

## 2. 转换一个资源包

下面把 `old-pack.zip` 升到库支持的最新格式，写成 `new-pack.zip`。原包不会被修改，
输出已存在时不会覆盖。把示例保存为 `ConvertPack.java`：

```java
import java.nio.file.Paths;
import top.syshub.viarp.api.UpgradeRequest;
import top.syshub.viarp.api.UpgradeResult;
import top.syshub.viarp.api.ViaResourcePack;

public class ConvertPack {
    public static void main(String[] args) throws Exception {
        UpgradeResult result = ViaResourcePack.convert(UpgradeRequest.builder(
                Paths.get("old-pack.zip"), Paths.get("new-pack.zip")).build());
        System.out.println("Output: " + result.output());
        for (String warning : result.warnings()) {
            System.err.println(warning);
        }
    }
}
```

不用 Gradle 也可以运行。在含有 `ConvertPack.java`、`old-pack.zip` 和 `libs/` 的目录执行：

```sh
javac -cp "libs/ViaResourcePack-api.jar" ConvertPack.java
# Windows
java -cp ".;libs/ViaResourcePack-api.jar" ConvertPack
# Linux / macOS
java -cp ".:libs/ViaResourcePack-api.jar" ConvertPack
```

## 3. 按需指定选项

- **先检查再转换**：`ViaResourcePack.inspect(source)` 读取源格式，`isUpgradable()` 告诉你能否升到默认目标。
  如果已选定目标，用 `ViaResourcePack.inspect(source, target)` 检查同一个目标。
- **指定目标格式**：在 `build()` 前调用 `.target(PackFormat.of(104, 0))`（需导入
  `top.syshub.viarp.pack.PackFormat`）。这里填的是**资源包格式号**，不是 Minecraft 版本号。
- **改变输出形态**：源可以是 ZIP 或目录，默认输出同种形态。需要输出目录时，用目录路径并调用
  `.outputKind(PackFileKind.DIRECTORY)`（需导入 `top.syshub.viarp.api.PackFileKind`）。
- **允许替换输出**：确认不需要旧输出后再调用 `.overwrite(true)`。这会整体替换输出路径，不会合并内容。
- **设置 ZIP 压缩等级**：在 `build()` 前调用 `.compressionLevel(0)` 到 `.compressionLevel(9)`。
  `0` 表示不压缩（条目使用 `STORED`），`1`–`9` 使用对应等级的 DEFLATE，`-1`（默认）使用 JDK 默认等级。
  只影响新建的 ZIP 输出，不受 ZIP 输入原有压缩方式影响；输出目录时不生效。
- **处理失败**：捕获 `UpgradeException`，用 `e.code()` 区分输出已存在、输入无效等情况，见下方[错误分类](#错误分类)。

## 公开入口

| 方法 | 说明 |
|------|------|
| `ViaResourcePack.version()` | 当前核心构建版本号（读取 JAR 清单的 `Implementation-Version`，缺失时返回 `"unknown"`）。 |
| `ViaResourcePack.latestTarget()` | 当前构建的最高支持目标格式（当前为 `104.0`，对应 Minecraft 26.4.1）。 |
| `ViaResourcePack.supportedTargets()` | 可接受的官方目标格式列表，升序且不含内部旧纹理标记 0 / 0.1；列表不可修改。 |
| `ViaResourcePack.inspect(Path)` | 以 `latestTarget()` 为目标识别源包，不修改文件。 |
| `ViaResourcePack.inspect(Path, PackFormat)` | 识别源包并判断能否升级到指定目标，不修改文件。 |
| `ViaResourcePack.convert(UpgradeRequest)` | 执行转换并把产物写到请求指定的输出路径。 |

### 类型

- `PackFileKind`：`ZIP` 或 `DIRECTORY`。
- `PackInspection`：`source()`、`inputKind()`、`isRecognized()`、`isLegacyTexturePack()`、
  `format()`、`target()`、`isUpgradable()`。其中 `isRecognized()` 为真时 `format()` 一定是当前构建
  已知的发行格式（或旧纹理包内部标记 0 / 0.1）；未能识别时 `format()` 是 `PackFormat.UNKNOWN`。
- `UpgradeRequest`：通过 `UpgradeRequest.builder(source, output)` 链式构造。
  - `target(PackFormat)` 默认 `ViaResourcePack.latestTarget()`；必须是 `supportedTargets()` 中的值。
  - `outputKind(PackFileKind)` 默认跟随输入：ZIP 输入输出 ZIP，目录输入输出目录；传 `null` 恢复默认。
  - `overwrite(boolean)` 默认 `false`：输出已存在时抛 `OUTPUT_EXISTS`；为 `true` 时整体替换输出路径
    （包括已存在的文件或目录）。
  - `compressionLevel(int)` 默认 `-1`（`UpgradeRequest.DEFAULT_COMPRESSION`）：输出 ZIP 的压缩等级。
    `0`（`UpgradeRequest.NO_COMPRESSION`）为不压缩（`STORED`），`1`–`9` 为 DEFLATE 等级，
    `-1` 为 JDK 默认等级。该设置独立于 ZIP 输入的压缩方式；输出目录时不生效。
- `UpgradeResult`：`source()`、`output()`、`outputKind()`、`sourceFormat()`、`targetFormat()`、
  `filesChanged()`、`changedFiles()`、`warnings()`。
  - `changedFiles()` 是按字典序排列的相对路径，包含新增、内容变化和已删除的文件；被删除的路径在产物中
    不再存在。`filesChanged()` 恒等于 `changedFiles().size()`。
  - `warnings()` 是核心迁移报告，不写入输出资源包，也不通过日志打印。
- `UpgradeException`（继承 `IOException`）：`code()` 返回 `ErrorCode`，底层原因在 `getCause()`。

### 错误分类

| ErrorCode | 触发场景 |
|------------|----------|
| `INVALID_ARGUMENT` | 请求为 `null`、目标格式不是受支持的官方格式、压缩等级不在 `-1` 到 `9` 之间，或输入/输出路径互相包含（含相等）。 |
| `INVALID_SOURCE` | 源路径不存在、不可读、不是普通文件或目录，不是合法 ZIP，`pack.mcmeta` 无法解析，或读取期间源发生变化。 |
| `UNRECOGNIZED_PACK` | 源既不是当前构建已知的发行格式，也不是可识别的旧纹理包。 |
| `NO_UPGRADE_ROUTE` | 已识别源格式，但目标不比源新，或没有向上的迁移路径。 |
| `OUTPUT_EXISTS` | 输出路径已存在且请求未开启 `overwrite`。 |
| `CONVERSION_FAILED` | 复制、迁移、打包或写出产物失败。 |

## 行为约定

- **不访问游戏环境**：不读取游戏目录、配置或缓存，也不查询本机安装的 Minecraft 版本。
- **源包只读**：目录与 ZIP 源建立只读路径索引；未改资源按需从源读取，只有迁移规则通过 `Path` 访问的资源才复制到临时工作区。ZIP 不会先整体解包，且每个完整读取的 ZIP 条目都会校验长度与 CRC。输出发布前会复核源包 SHA-1。
  复制/解压期间会校验源快照，检测到变化则报 `INVALID_SOURCE`。
- **不进行原地转换**：输出路径不能等于源路径，不能位于源目录内部，也不能包含源路径。需要覆盖输出时也要保持
  两者互不包含。
- **URL/文件名不参与猜测**：只按根 `pack.mcmeta` 或旧纹理布局识别格式；输出路径的前缀、后缀不决定输出形态，
  输出形态由 `outputKind`（默认输入形态）决定。
- **ZIP 产物可复现**：条目按路径排序、时间戳固定为 0，相同输入、目标与压缩等级得到逐字节相同的 ZIP。
- **安全限制沿用核心引擎**：ZIP 解压检查路径穿越、重复/冲突条目、条目数、单条目大小和总大小预算。
- **Java 8 字节码**：API 与 core 一致，只用 JDK 8 API，不引入任何外部依赖。

## 构建与验证

```bash
./gradlew :api:test
./gradlew :api:jar
./gradlew checkArchitecture
```

测试位于 `api/src/test/java/top/syshub/viarp/api/ViaResourcePackApiTest.java`。
