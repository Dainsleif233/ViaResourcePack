# Minecraft 资源包格式源码 Diff 资料索引

本目录按资源包格式（`pack_format`）整理来自本地反混淆源码补丁（`refer/diff/`）的详细变更资料，供规则设计、兼容性边界判定与调试对照使用。

## 收录目录

| 格式边 | 源码补丁基准 | 资料入口 | 状态 |
| --- | --- | --- | --- |
| `1 → 2` | `refer/diff/1.8.8@feather..15w31a@feather.patch` | [format-1-to-2/README.md](format-1-to-2/README.md) | 已整理 |
| `2 → 3` | `refer/diff/1.10.2@feather..16w32a@feather.patch` | [format-2-to-3/README.md](format-2-to-3/README.md) | 已整理 |
| `3 → 4` | `refer/diff/17w47b@feather..17w48a@feather.patch` | [format-3-to-4/README.md](format-3-to-4/README.md) | 已整理 |

## 阅读约定

1. **映射符号体系**：源码引用采用补丁中的 Feather 映射类名与方法名，并附补丁行号范围（如 `ModelTransformations.java:19170–19194`），可在补丁原文中直接定位。个别方法或字段若在反编译补丁中以混淆/中间签名出现（如 `public float a(...)`、`f_51043531`），文档按补丁原文写出并说明其语义位置。
2. **快照起点与整段格式 `2` 之间的边界**：`15w31a` 是首次把 `pack_format` 从 `1` 升至 `2` 的快照，但整个格式 `2`（`15w31a` 至 `1.10.2`）在后续 1.9 快照与正式版中还有追加修改（例如音效事件大规模重命名、`sounds.json` 字段变化、鞘翅、滞留药水等）。每篇分卷会明确区分 **“15w31a 源码实证”** 与 **“1.9 后续正式版对照”**。
3. **仅作源码证据记录**：这里的资料客观记录客户端与共享逻辑对资源的真实读取和渲染改动；ViaResourcePack 实际执行的转换子集、拒绝条件与测试验证范围以 [docs/research/classic-pack-formats.md](../research/classic-pack-formats.md) 与源码为准。
