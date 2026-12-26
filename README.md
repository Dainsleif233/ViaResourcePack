# ViaResourcePack

[English](README.en.md)

一个让 Minecraft 加载更早版本资源包的 Fabric 客户端模组/工具。

## 已知限制

只能自动迁移有明确对应关系的内容。旧纹理图集中未映射的格子、被移除的资源，以及部分自定义模型、着色器和其他模组格式，可能需要手动调整。  
日志会报告已发现但未处理的情况，并给出缓存条目内 `warnings.txt` 的位置；复用缓存时仍可查看此报告。

## CLI

以 CLI 工具形式运行。见 [docs/CLI.md](docs/CLI.md)。

## API

提供可调用的 API 接口。见 [docs/API.md](docs/API.md)。
