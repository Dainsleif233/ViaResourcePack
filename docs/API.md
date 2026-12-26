# 纯转换 API

独立的 Gradle 子项目 `:api`（`api/`）在 `top.syshub.viarp.api` 包中提供不依赖 Fabric 或 Minecraft
的纯 Java 转换入口，通过 `api(project(":core"))` 使用纯转换引擎 `:core`。产物是
`api/build/libs/ViaResourcePack-api-<version>.jar`；以普通 JAR 方式独立运行时，类路径需要同时包含
它依赖的 `core/build/libs/ViaResourcePack-core-<version>.jar`。

命令行工具 `:cli`（`cli/`）只通过本 API 工作，用法与输出约定见 [CLI.md](CLI.md)。

它只读写调用方指定的源路径与输出路径：不访问游戏目录，不读写配置，不使用或生成转换缓存，
不查询当前安装的 Minecraft 版本。转换在系统临时目录中的私有工作树完成，完成后清理临时目录；
源资源包始终只读。

## 快速示例

```java
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import top.syshub.viarp.api.ErrorCode;
import top.syshub.viarp.api.PackInspection;
import top.syshub.viarp.api.UpgradeException;
import top.syshub.viarp.api.UpgradeRequest;
import top.syshub.viarp.api.UpgradeResult;
import top.syshub.viarp.api.ViaResourcePack;
import top.syshub.viarp.pack.PackFormat;

public class Example {
    public static void main(String[] args) throws Exception {
        Path source = Paths.get("old-pack.zip");
        PackInspection inspection = ViaResourcePack.inspect(source);
        System.out.println(ViaResourcePack.version() + " latest=" + ViaResourcePack.latestTarget()
                + " detected=" + inspection.format() + " upgradable=" + inspection.isUpgradable());
        if (!inspection.isUpgradable()) {
            return;
        }

        UpgradeRequest request = UpgradeRequest.builder(source, Paths.get("new-pack.zip"))
                .target(PackFormat.of(104, 0))   // 可省略，默认 ViaResourcePack.latestTarget()
                // .outputKind(PackFileKind.DIRECTORY) // 可省略，默认跟随输入形态
                .overwrite(false)                // 默认不覆盖已存在的输出
                .build();
        try {
            UpgradeResult result = ViaResourcePack.convert(request);
            System.out.println("changed=" + result.filesChanged());
            List<String> files = result.changedFiles();
            List<String> warnings = result.warnings();
            System.out.println(files + " / " + warnings);
        } catch (UpgradeException e) {
            if (e.code() == ErrorCode.OUTPUT_EXISTS) {
                System.err.println("输出已存在：" + e.getMessage());
            } else {
                throw e;
            }
        }
    }
}
```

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
- `UpgradeResult`：`source()`、`output()`、`outputKind()`、`sourceFormat()`、`targetFormat()`、
  `filesChanged()`、`changedFiles()`、`warnings()`。
  - `changedFiles()` 是按字典序排列的相对路径，包含新增、内容变化和已删除的文件；被删除的路径在产物中
    不再存在。`filesChanged()` 恒等于 `changedFiles().size()`。
  - `warnings()` 是核心迁移报告，不写入输出资源包，也不通过日志打印。
- `UpgradeException`（继承 `IOException`）：`code()` 返回 `ErrorCode`，底层原因在 `getCause()`。

### 错误分类

| ErrorCode | 触发场景 |
|------------|----------|
| `INVALID_ARGUMENT` | 请求为 `null`、目标格式不是受支持的官方格式，或输入/输出路径互相包含（含相等）。 |
| `INVALID_SOURCE` | 源路径不存在、不可读、不是普通文件或目录，不是合法 ZIP，`pack.mcmeta` 无法解析，或读取期间源发生变化。 |
| `UNRECOGNIZED_PACK` | 源既不是当前构建已知的发行格式，也不是可识别的旧纹理包。 |
| `NO_UPGRADE_ROUTE` | 已识别源格式，但目标不比源新，或没有向上的迁移路径。 |
| `OUTPUT_EXISTS` | 输出路径已存在且请求未开启 `overwrite`。 |
| `CONVERSION_FAILED` | 复制、迁移、打包或写出产物失败。 |

## 行为约定

- **源包只读**：目录源先复制到临时工作树，ZIP 源先安全解压到临时工作树；之后只修改工作树中的副本。
  复制/解压期间会校验源快照，检测到变化则报 `INVALID_SOURCE`。
- **不进行原地转换**：输出路径不能等于源路径，不能位于源目录内部，也不能包含源路径。需要覆盖输出时也要保持
  两者互不包含。
- **URL/文件名不参与猜测**：只按根 `pack.mcmeta` 或旧纹理布局识别格式；输出路径的前缀、后缀不决定输出形态，
  输出形态由 `outputKind`（默认输入形态）决定。
- **ZIP 产物可复现**：条目按路径排序、时间戳固定为 0，相同输入与目标得到逐字节相同的 ZIP。
- **安全限制沿用核心引擎**：ZIP 解压检查路径穿越、重复/冲突条目、条目数、单条目大小和总大小预算。
- **Java 8 字节码**：API 与 core 一致，只用 JDK 8 API，不引入任何外部依赖。

## 构建与验证

```bash
./gradlew :api:test
./gradlew :api:jar
./gradlew :core:jar
./gradlew checkArchitecture
```

测试位于 `api/src/test/java/top/syshub/viarp/api/ViaResourcePackApiTest.java`。
