# 语言键：不可替换前缀

## 1. 规则

104.0 的 `ClientLanguage`（`refer/diff/103.0-104.0.patch:6247`）在加载每个语言文件时检查来源包：

```java
private static final Set<String> NON_REPLACEABLE_PREFIXES = Set.of("menu.custom_options", "menu.custom_screen_info");
...
boolean isBuiltIn = resource.knownPackInfo().map(KnownPack::isVanilla).orElse(false);
Language.loadFromJson(inputStream, (key, value) -> {
   if (!isBuiltIn && !NON_REPLACEABLE_PREFIXES.stream().noneMatch(key::startsWith)) {
      LOGGER.warn("Rejected language key {} from pack {} - this key cannot be replaced", key, resource.sourcePackId());
   } else {
      translations.put(key, value);
   }
});
```

要点：

- 判定是 `startsWith`，不是按词分隔。`menu.custom_options`、`menu.custom_options.foo.bar`、`menu.custom_options_extra` 都命中。
- 只有「原版包」（`KnownPack::isVanilla`）可以替换这些键。资源包、模组内置包、转换后的包都算非原版。
- 被拒绝的键不会写入翻译表，客户端保留原版值；同时每个键打一行 `Rejected language key ...` 日志。
- 规则与文件所在命名空间无关：`assets/<namespace>/lang/<locale>.json` 里的键都进同一张全局表。

## 2. 对旧包的影响

旧包如果在 `assets/minecraft/lang/*.json` 里覆写了这两个前缀下的键（例如自定义 `menu.custom_options.*` 文案），104.0 起这些覆写完全不生效。改名、挪到别的命名空间、改成数据驱动都没有用：客户端在加载时就拒绝了。

## 3. 可迁移性

没有等价迁移。能做的只有两件事：

1. **保留 + 告警**：条目还在，但永不生效。
2. **删除 + 告警**：按红线 13 的「删除无消费者的资源」，把死的键从转换后的工作副本里去掉，并在告警里说明原因（这些键只接受原版包的值，客户端会拒绝资源包覆写）。

已按 2 实现（`core/src/main/java/top/syshub/viarp/convert/modern/Lang104Upgrades.java`）：保留只会让客户端继续打 `Rejected language key` 日志，而作者意图无论如何都无法恢复；删除是唯一有实际效果的操作。原始包不被修改（转换只改工作副本），作者随时可以查看原文件。

## 4. 实现

- 只处理 `assets/minecraft/lang/*.json`（红线 13：其他自定义命名空间一般不动）。
- 解析失败的文件保持原样并告警，不猜（`UpgradeWorkspace.readObject`）。
- 一次告警按文件汇总（删除的键数量与前几个键名），不一键一行。
- 没有命中时不告警，也不改写文件（红线 15）。
- 单测 `ModernFormat104UpgradeTest` 覆盖前缀命中（含 `menu.custom_options_extra`）、无命中与其它命名空间。
