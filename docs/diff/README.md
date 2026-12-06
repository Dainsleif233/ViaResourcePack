# Minecraft 资源包格式源码 Diff 资料索引

本目录按资源包格式（`pack_format`）整理来自本地反混淆源码补丁（`refer/diff/`）的详细变更资料，供规则设计、兼容性边界判定与调试对照使用。

## 收录目录

| 格式边 | 源码补丁基准 | 资料入口 | 状态 |
| --- | --- | --- | --- |
| `1 → 2` | `refer/diff/1.8.9@mcp..1.9@mcp.patch` | [format-1-to-2/README.md](format-1-to-2/README.md) | 已完善 |
| `2 → 3` | `refer/diff/1.10.2@mcp..1.11@mcp.patch` | [format-2-to-3/README.md](format-2-to-3/README.md) | 已完善 |
| `3 → 4` | `refer/diff/1.12.2@mcp..1.13@mcp.patch` | [format-3-to-4/README.md](format-3-to-4/README.md) | 已完善 |
| `4 → 5` | `refer/diff/1.14.4@mojmap..1.15@mojmap.patch` | [format-4-to-5/README.md](format-4-to-5/README.md) | 已完善 |
| `5 → 6` | `refer/diff/1.15.2@mojmap..1.16.2@mojmap.patch` | [format-5-to-6/README.md](format-5-to-6/README.md) | 已完善 |
| `6 → 7` | `refer/diff/1.16.5@mojmap..1.17@mojmap.patch` | [format-6-to-7/README.md](format-6-to-7/README.md) | 已完善 |
| `7 → 8` | `refer/diff/1.17.1@mojmap..1.18@mojmap.patch` | [format-7-to-8/README.md](format-7-to-8/README.md) | 已完善 |
| `8 → 9` | `refer/diff/1.18.2@mojmap..1.19@mojmap.patch` | [format-8-to-9/README.md](format-8-to-9/README.md) | 已建立 |
| `9 → 11` | `refer/diff/1.19.2@mojmap..22w42a@mojmap.patch` | [format-9-to-11/README.md](format-9-to-11/README.md) | 已建立 |
| `11 → 12` | `refer/diff/22w44a@mojmap..22w45a@mojmap.patch` | [format-11-to-12/README.md](format-11-to-12/README.md) | 已建立 |
| `12 → 13` | `refer/diff/23w07a@mojmap..1.19.4-pre1@mojmap.patch` | [format-12-to-13/README.md](format-12-to-13/README.md) | 已建立 |
| `13 → 14` | `refer/diff/23w13a@mojmap..23w14a@mojmap.patch` | [format-13-to-14/README.md](format-13-to-14/README.md) | 已建立 |
| `14 → 15` | `refer/diff/23w16a@mojmap..23w17a@mojmap.patch` | [format-14-to-15/README.md](format-14-to-15/README.md) | 已建立 |
| `15 → 16` | `refer/diff/1.20.1@mojmap..23w31a@mojmap.patch` | [format-15-to-16/README.md](format-15-to-16/README.md) | 已建立 |
| `16 → 17` | `refer/diff/23w31a@mojmap..23w32a@mojmap.patch` | [format-16-to-17/README.md](format-16-to-17/README.md) | 已建立 |
| `18 → 19` | `refer/diff/18-19.patch` | [format-18-to-19/README.md](format-18-to-19/README.md) | 已建立 |
| `19 → 20` | `refer/diff/19-20.patch` | [format-19-to-20/README.md](format-19-to-20/README.md) | 已建立 |
| `20 → 21` | `refer/diff/20-21.patch` | [format-20-to-21/README.md](format-20-to-21/README.md) | 已建立 |
| `21 → 22` | `refer/diff/21-22.patch` | [format-21-to-22/README.md](format-21-to-22/README.md) | 已建立 |
| `22 → 24` | `refer/diff/22-24.patch` | [format-22-to-24/README.md](format-22-to-24/README.md) | 已建立 |
| `24 → 25` | `refer/diff/24-25.patch` | [format-24-to-25/README.md](format-24-to-25/README.md) | 已建立 |
| `25 → 26` | `refer/diff/25-26.patch` | [format-25-to-26/README.md](format-25-to-26/README.md) | 已建立 |
| `26 → 28` | `refer/diff/26-28.patch` | [format-26-to-28/README.md](format-26-to-28/README.md) | 已建立 |
| `28 → 29` | `refer/diff/28-29.patch` | [format-28-to-29/README.md](format-28-to-29/README.md) | 已建立 |
| `29 → 30` | `refer/diff/29-30.patch` | [format-29-to-30/README.md](format-29-to-30/README.md) | 已建立 |
| `30 → 31` | `refer/diff/30-31.patch` | [format-30-to-31/README.md](format-30-to-31/README.md) | 已建立 |
| `31 → 32` | `refer/diff/31-32.patch` | [format-31-to-32/README.md](format-31-to-32/README.md) | 已建立 |
| `32 → 33` | `refer/diff/32-33.patch` | [format-32-to-33/README.md](format-32-to-33/README.md) | 已建立 |
| `33 → 34` | `refer/diff/33-34.patch` | [format-33-to-34/README.md](format-33-to-34/README.md) | 已建立 |
| `34 → 35` | `refer/diff/34-35.patch` | [format-34-to-35/README.md](format-34-to-35/README.md) | 已建立 |
| `35 → 36` | `refer/diff/35-36.patch` | [format-35-to-36/README.md](format-35-to-36/README.md) | 已建立 |
| `36 → 37` | `refer/diff/36-37.patch` | [format-36-to-37/README.md](format-36-to-37/README.md) | 已建立 |
| `37 → 38` | `refer/diff/37-38.patch` | [format-37-to-38/README.md](format-37-to-38/README.md) | 已建立 |
| `38 → 39` | `refer/diff/38-39.patch` | [format-38-to-39/README.md](format-38-to-39/README.md) | 已建立 |
| `39 → 40` | `refer/diff/39-40.patch` | [format-39-to-40/README.md](format-39-to-40/README.md) | 已建立 |
| `40 → 41` | `refer/diff/40-41.patch` | [format-40-to-41/README.md](format-40-to-41/README.md) | 已建立 |
| `41 → 42` | `refer/diff/41-42.patch` | [format-41-to-42/README.md](format-41-to-42/README.md) | 已建立 |
| `42 → 43` | `refer/diff/42-43.patch` | [format-42-to-43/README.md](format-42-to-43/README.md) | 已建立 |
| `43 → 44` | `refer/diff/43-44.patch` | [format-43-to-44/README.md](format-43-to-44/README.md) | 已建立 |
| `44 → 45` | `refer/diff/44-45.patch` | [format-44-to-45/README.md](format-44-to-45/README.md) | 已建立 |
| `45 → 46` | `refer/diff/45-46.patch` | [format-45-to-46/README.md](format-45-to-46/README.md) | 已建立 |
| `46 → 47` | `refer/diff/46-47.patch` | [format-46-to-47/README.md](format-46-to-47/README.md) | 已建立 |
| `47 → 48` | `refer/diff/47-48.patch` | [format-47-to-48/README.md](format-47-to-48/README.md) | 已建立 |
| `48 → 49` | `refer/diff/48-49.patch` | [format-48-to-49/README.md](format-48-to-49/README.md) | 已建立 |
| `49 → 50` | `refer/diff/49-50.patch` | [format-49-to-50/README.md](format-49-to-50/README.md) | 已建立 |
| `50 → 51` | `refer/diff/50-51.patch` | [format-50-to-51/README.md](format-50-to-51/README.md) | 已建立 |
| `51 → 52` | `refer/diff/51-52.patch` | [format-51-to-52/README.md](format-51-to-52/README.md) | 已建立 |
| `52 → 53` | `refer/diff/52-53.patch` | [format-52-to-53/README.md](format-52-to-53/README.md) | 已建立 |
| `53 → 54` | `refer/diff/53-54.patch` | [format-53-to-54/README.md](format-53-to-54/README.md) | 已建立 |
| `54 → 55` | `refer/diff/54-55.patch` | [format-54-to-55/README.md](format-54-to-55/README.md) | 已建立 |
| `55 → 56` | `refer/diff/55-56.patch` | [format-55-to-56/README.md](format-55-to-56/README.md) | 已建立 |
| `56 → 57` | `refer/diff/56-57.patch` | [format-56-to-57/README.md](format-56-to-57/README.md) | 已建立 |
| `57 → 58` | `refer/diff/57-58.patch` | [format-57-to-58/README.md](format-57-to-58/README.md) | 已建立 |
| `58 → 59` | `refer/diff/58-59.patch` | [format-58-to-59/README.md](format-58-to-59/README.md) | 已建立 |
| `59 → 60` | `refer/diff/59-60.patch` | [format-59-to-60/README.md](format-59-to-60/README.md) | 已建立 |
| `60 → 61` | `refer/diff/60-61.patch` | [format-60-to-61/README.md](format-60-to-61/README.md) | 已建立 |
| `61 → 62` | `refer/diff/61-62.patch` | [format-61-to-62/README.md](format-61-to-62/README.md) | 已建立 |
| `62 → 63` | `refer/diff/62-63.patch` | [format-62-to-63/README.md](format-62-to-63/README.md) | 已建立 |
| `63 → 64` | `refer/diff/63-64.patch` | [format-63-to-64/README.md](format-63-to-64/README.md) | 已建立 |
| `64 → 65.0` | `refer/diff/64-65.0.patch` | [format-64-to-65/README.md](format-64-to-65/README.md) | 已建立 |
| `65.0 → 65.1` | `refer/diff/65.0-65.1.patch` | [format-65.0-to-65.1/README.md](format-65.0-to-65.1/README.md) | 已建立 |
| `65.1 → 65.2` | `refer/diff/65.1-65.2.patch` | [format-65.1-to-65.2/README.md](format-65.1-to-65.2/README.md) | 已建立 |
| `65.2 → 66.0` | `refer/diff/65.2-66.0.patch` | [format-65.2-to-66.0/README.md](format-65.2-to-66.0/README.md) | 已建立 |
| `66.0 → 67.0` | `refer/diff/66.0-67.0.patch` | [format-66.0-to-67.0/README.md](format-66.0-to-67.0/README.md) | 已建立 |
| `67.0 → 68.0` | `refer/diff/67.0-68.0.patch` | [format-67.0-to-68.0/README.md](format-67.0-to-68.0/README.md) | 已建立 |
| `70.0 → 70.1` | `refer/diff/70.0-70.1.patch` | [format-70.0-to-70.1/README.md](format-70.0-to-70.1/README.md) | 已建立 |
| `70.1 → 71.0` | `refer/diff/70.1-71.0.patch` | [format-70.1-to-71.0/README.md](format-70.1-to-71.0/README.md) | 已建立 |
| `68.0 → 69.0` | `refer/diff/68.0-69.0.patch` | [format-68.0-to-69.0/README.md](format-68.0-to-69.0/README.md) | 已建立 |
| `69.0 → 70.0` | `refer/diff/69.0-70.0.patch` | [format-69-to-70/README.md](format-69-to-70/README.md) | 已建立 |
| `71.0 → 72.0` | `refer/diff/71.0-72.0.patch` | [format-71.0-to-72.0/README.md](format-71.0-to-72.0/README.md) | 已建立 |
| `72.0 → 73.0` | `refer/diff/72.0-73.0.patch` | [format-72.0-to-73.0/README.md](format-72.0-to-73.0/README.md) | 已建立 |
| `73.0 → 74.0` | `refer/diff/73.0-74.0.patch` | [format-73-to-74/README.md](format-73-to-74/README.md) | 已建立 |
| `74.0 → 75.0` | `refer/diff/74.0-75.0.patch` | [format-74.0-to-75.0/README.md](format-74.0-to-75.0/README.md) | 已建立 |
| `75.0 → 76.0` | `refer/diff/75.0-76.0.patch` | [format-75.0-to-76.0/README.md](format-75.0-to-76.0/README.md) | 已建立 |
| `76.0 → 77.0` | `refer/diff/76.0-77.0.patch` | [format-76.0-to-77.0/README.md](format-76.0-to-77.0/README.md) | 已建立 |
| `77.0 → 78.0` | `refer/diff/77.0-78.0.patch` | [format-77.0-to-78.0/README.md](format-77.0-to-78.0/README.md) | 已建立 |
| `78.0 → 78.1` | `refer/diff/78.0-78.1.patch` | [format-78.0-to-78.1/README.md](format-78.0-to-78.1/README.md) | 已建立 |
| `78.1 → 79.0` | `refer/diff/78.1-79.0.patch` | [format-78.1-to-79.0/README.md](format-78.1-to-79.0/README.md) | 已建立 |
| `79.0 → 80.0` | `refer/diff/79.0-80.0.patch` | [format-79.0-to-80.0/README.md](format-79.0-to-80.0/README.md) | 已建立 |
| `80.0 → 81.0` | `refer/diff/80.0-81.0.patch` | [format-80.0-to-81.0/README.md](format-80.0-to-81.0/README.md) | 已建立 |
| `81.0 → 81.1` | `refer/diff/81.0-81.1.patch` | [format-81.0-to-81.1/README.md](format-81.0-to-81.1/README.md) | 已建立 |
| `81.1 → 82.0` | `refer/diff/81.1-82.0.patch` | [format-81.1-to-82.0/README.md](format-81.1-to-82.0/README.md) | 已建立 |
| `82.0 → 83.0` | `refer/diff/82.0-83.0.patch` | [format-82.0-to-83.0/README.md](format-82.0-to-83.0/README.md) | 已建立 |
| `83.0 → 84.0` | `refer/diff/83.0-84.0.patch` | [format-83.0-to-84.0/README.md](format-83.0-to-84.0/README.md) | 已建立 |
| `84.0 → 85.0` | `refer/diff/84.0-85.0.patch` | [format-84.0-to-85.0/README.md](format-84.0-to-85.0/README.md) | 已建立 |
| `85.0 → 86.0` | `refer/diff/85.0-86.0.patch` | [format-85.0-to-86.0/README.md](format-85.0-to-86.0/README.md) | 已建立 |
| `86.0 → 86.1` | `refer/diff/86.0-86.1.patch` | [format-86.0-to-86.1/README.md](format-86.0-to-86.1/README.md) | 已建立 |
| `86.1 → 86.2` | `refer/diff/86.1-86.2.patch` | [format-86.1-to-86.2/README.md](format-86.1-to-86.2/README.md) | 已建立 |
| `86.2 → 87.0` | `refer/diff/86.2-87.0.patch` | [format-86.2-to-87.0/README.md](format-86.2-to-87.0/README.md) | 已建立 |
| `87.0 → 88.0` | `refer/diff/87.0-88.0.patch` | [format-87.0-to-88.0/README.md](format-87.0-to-88.0/README.md) | 已建立 |
| `88.0 → 89.0` | `refer/diff/88.0-89.0.patch` | [format-88.0-to-89.0/README.md](format-88.0-to-89.0/README.md) | 已建立 |
| `89.0 → 90.0` | `refer/diff/89.0-90.0.patch` | [format-89.0-to-90.0/README.md](format-89.0-to-90.0/README.md) | 已建立 |
| `90.0 → 91.0` | `refer/diff/90.0-91.0.patch` | [format-90.0-to-91.0/README.md](format-90.0-to-91.0/README.md) | 已建立 |
| `91.0 → 92.0` | `refer/diff/91.0-92.0.patch` | [format-91.0-to-92.0/README.md](format-91.0-to-92.0/README.md) | 已建立 |
| `93.0 → 94.0` | `refer/diff/93.0-94.0.patch` | [format-93.0-to-94.0/README.md](format-93.0-to-94.0/README.md) | 已建立 |
| `92.0 → 93.0` | `refer/diff/92.0-93.0.patch` | [format-92.0-to-93.0/README.md](format-92.0-to-93.0/README.md) | 已建立 |
| `94.0 → 95.0` | `refer/diff/94.0-95.0.patch` | [format-94.0-to-95.0/README.md](format-94.0-to-95.0/README.md) | 已建立 |
| `95.0 → 96.0` | `refer/diff/95.0-96.0.patch` | [format-95.0-to-96.0/README.md](format-95.0-to-96.0/README.md) | 已建立 |
| `96.0 → 97.0` | `refer/diff/96.0-97.0.patch` | [format-96.0-to-97.0/README.md](format-96.0-to-97.0/README.md) | 已建立 |
| `97.1 → 98.0` | `refer/diff/97.1-98.0.patch` | [format-97.1-to-98.0/README.md](format-97.1-to-98.0/README.md) | 已建立 |
| `97.0 → 97.1` | `refer/diff/97.0-97.1.patch` | [format-97.0-to-97.1/README.md](format-97.0-to-97.1/README.md) | 已建立 |
| `98.0 → 99.0` | `refer/diff/98.0-99.0.patch` | [format-98.0-to-99.0/README.md](format-98.0-to-99.0/README.md) | 已建立 |
| `99.0 → 100.0` | `refer/diff/99.0-100.0.patch` | [format-99.0-to-100.0/README.md](format-99.0-to-100.0/README.md) | 已建立 |
| `100.0 → 100.1` | `refer/diff/100.0-100.1.patch` | [format-100.0-to-100.1/README.md](format-100.0-to-100.1/README.md) | 已建立 |
| `100.1 → 100.2` | `refer/diff/100.1-100.2.patch` | [format-100.1-to-100.2/README.md](format-100.1-to-100.2/README.md) | 已建立 |
| `100.2 → 101.0` | `refer/diff/100.2-101.0.patch` | [format-100.2-to-101.0/README.md](format-100.2-to-101.0/README.md) | 已建立 |
| `101.0 → 102.0` | `refer/diff/101.0-102.0.patch` | [format-101.0-to-102.0/README.md](format-101.0-to-102.0/README.md) | 已建立 |
| `102.0 → 103.0` | `refer/diff/102.0-103.0.patch` | [format-102.0-to-103.0/README.md](format-102.0-to-103.0/README.md) | 已建立 |
| `103.0 → 104.0` | `refer/diff/103.0-104.0.patch` | [format-103.0-to-104.0/README.md](format-103.0-to-104.0/README.md) | 已建立 |

## 阅读约定

1. **映射符号体系**：
   - 早期系列（`1 → 2`、`2 → 3`、`3 → 4`）文档均基于完整的正式版 MCP 补丁（`1.8.9@mcp..1.9@mcp.patch`、`1.10.2@mcp..1.11@mcp.patch` 与 `1.12.2@mcp..1.13@mcp.patch`），统一采用官方 MCP 映射类名与方法名（如 `LegacyResourcePackWrapper`、`ModelBakery`、`BlockFluidRenderer`、`Locale`）；
   - 从 `4 → 5` 起全面采用官方 Mojang 命名规范（Mojang Official Mappings，`mojmap`），使用现代官方类名与方法名（如 `OptionInstance`、`KeyframeAnimations`、`WardenAnimation`、`EffectRenderingInventoryScreen`、`ShaderInstance` 等）；所有引用均附补丁行号范围，可在补丁原文中直接定位。
2. **完整生命周期与快照基准对照**：
   - 相比于仅涵盖首个升号快照的局部补丁，以完整正式版生命周期为基准能够全面捕捉到格式变更涉及的所有实体拆分、新生物/方块渲染器、GUI 容器重构、语言格式突变与协议版本号演进。
3. **仅作源码证据记录**：这里的资料客观记录客户端与共享逻辑对资源的真实读取和渲染改动；ViaResourcePack 实际执行的转换子集、拒绝条件与测试验证范围以 [docs/research/classic-pack-formats.md](../research/classic-pack-formats.md) 与源码为准。
