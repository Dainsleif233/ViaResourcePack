# 元数据过滤器与客户端选项系统重构

> 依据源码补丁：[1.18.2@mojmap..1.19@mojmap.patch](../../../refer/diff/1.18.2@mojmap..1.19@mojmap.patch)（核心类：`OptionInstance.java`、`Options.java`、`ChatPreviewRequests.java`、`ProfileKeyPairManager.java`）。

在 Minecraft 1.19（格式 **9**）中，除了世界与生物内容的扩充外，底层在资源包元数据控制与客户端游戏选项框架上完成了两次极为重要的结构化演进。

---

## 一、`pack.mcmeta` 新增过滤器（`filter`）语法

在 1.19 之前，Minecraft 的资源包加载栈是完全自底向上简单覆盖的（高优先级资源包遮盖低优先级资源包的同名文件）。如果一个资源包只希望修改某些特定内容、而强制屏蔽下层包的某些文件，过去没有任何官方途径能够实现。

### 1. `filter.block` 结构规范
1.19 官方在 `pack.mcmeta` 中引入了可选的 `filter` 节：
```json
{
  "pack": {
    "pack_format": 9,
    "description": "Custom Filter Example"
  },
  "filter": {
    "block": [
      {
        "namespace": "minecraft",
        "path": "sounds/.*"
      },
      {
        "namespace": "minecraft",
        "path": "textures/entity/creeper/.*"
      }
    ]
  }
}
```

### 2. 核心工作机制
- **正则表达式匹配**：`namespace` 与 `path` 均支持标准正则表达式；
- **排他性屏蔽**：命中的下层文件在资源管理器构建资源索引时将被直接丢弃（视为不存在）；
- **向后兼容性与红线 12 判定**：
  - 该属性完全是可选的（Optional）；
  - 旧资源包（格式 1 – 8）不包含该属性时，游戏客户端保持完全一致的默认覆盖行为；
  - 因此在 ViaResourcePack 的升级管线中，`case 9` 属于标准的 **A 类单纯新增特性**，升级器无需为旧包捏造任何过滤器规则。

---

## 二、客户端选项系统彻底重构（`OptionInstance<T>`）

在 1.18.2 及以前，客户端的设置项分散在 `Option.java`（使用复杂的枚举与匿名内部类实现）：
```java
// 1.18.2 旧设计
public static final ProgressOption FOV = new ProgressOption("options.fov", ...);
public static final CycleOption CHAT_VISIBILITY = CycleOption.create(...);
```
这种设计导致类型安全性差、无法在运行时动态注入提示框（Tooltip）、且不同选项的存储和验证逻辑高度割裂。

### 1. 废除旧 `Option.java`
1.19 彻底删除了 `net/minecraft/client/Option.java`（净删除 579 行代码），以及多个派生类：
- `CycleOption.java`（删除）
- `ProgressOption.java`（删除）
- `FullscreenResolutionProgressOption.java`（删除）
- `LogaritmicProgressOption.java`（删除）

### 2. 引入泛型容器 `OptionInstance<T>`
新增 `net/minecraft/client/OptionInstance.java`（+425 行代码）：
```java
public final class OptionInstance<T> {
   private final Component caption;
   private final OptionInstance.TooltipSupplier<T> tooltip;
   private final Function<T, Component> toString;
   private final OptionInstance.ValueSet<T> values;
   private final Codec<T> codec;
   private final T initialValue;
   private final Consumer<T> onValueUpdate;
   private T value;
   ...
}
```
- **强类型与编解码器绑定**：每个选项通过 Mojang DataFixerUpper 的 `Codec<T>` 负责向 `options.txt` 序列化与反序列化；
- **动态悬浮提示（Tooltips）**：选项直接内建 `TooltipSupplier`，鼠标悬浮时展示本地化说明；
- **安全值域验证（ValueSet）**：严格校验玩家配置的参数范围，防止非法数值注入。

---

## 三、安全聊天与公钥签名体系初始化

1.19 为应对多人联机环境下的言论安全，开启了基于加密签名的聊天架构改造：
- **公私钥管理器（`ProfileKeyPairManager.java`，+162 行）**：客户端启动时连接 Mojang Yggdrasil 认证服务器获取公私钥对；
- **聊天消息预览（`ChatPreviewRequests.java` / `ClientChatPreview.java`）**：在发送包含样式和命令的消息前，向服务器请求实时预览；
- **HUD 交互调整**：`ChatComponent.java` 针对签名消息引入了指示器边框与未经验证的警告标识。
