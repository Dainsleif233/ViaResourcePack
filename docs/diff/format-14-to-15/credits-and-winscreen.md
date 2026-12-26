# 演职员名单数据结构重构与终末之诗屏幕演进

---

## 1. 源码变更背景与事实（`WinScreen.java`）

在 Minecraft 快照 **23w17a** 中，Mojang 对终末之诗与演职员名单界面（`WinScreen.java`，补丁原文位于 `refer/diff/23w16a@mojmap..23w17a@mojmap.patch:2103`）的 JSON 反序列化逻辑进行了破坏性重构，将使用了数个主版本的 `texts/credits.json` 架构推翻重整。

### 1.1 核心反序列化代码对比

```diff
--- a/net/minecraft/client/gui/screens/WinScreen.java
+++ b/net/minecraft/client/gui/screens/WinScreen.java
@@ -184,19 +195,29 @@
          this.addEmptyLine();
          this.addEmptyLine();
 
-         for (JsonElement jsonElement2 : jsonObject.getAsJsonArray("titles")) {
+         for (JsonElement jsonElement2 : jsonObject.getAsJsonArray("disciplines")) {
             JsonObject jsonObject2 = jsonElement2.getAsJsonObject();
-            String string2 = jsonObject2.get("title").getAsString();
-            JsonArray jsonArray3 = jsonObject2.getAsJsonArray("names");
-            this.addCreditsLine(Component.literal(string2).withStyle(ChatFormatting.GRAY), false);
-
-            for (JsonElement jsonElement3 : jsonArray3) {
-               String string3 = jsonElement3.getAsString();
-               this.addCreditsLine(Component.literal("           ").append(string3).withStyle(ChatFormatting.WHITE), false);
+            String string2 = jsonObject2.get("discipline").getAsString();
+            if (StringUtils.isNotEmpty(string2)) {
+               this.addCreditsLine(Component.literal(string2).withStyle(ChatFormatting.YELLOW), true);
+               this.addEmptyLine();
+               this.addEmptyLine();
             }
 
-            this.addEmptyLine();
-            this.addEmptyLine();
+            for (JsonElement jsonElement3 : jsonObject2.getAsJsonArray("titles")) {
+               JsonObject jsonObject3 = jsonElement3.getAsJsonObject();
+               String string3 = jsonObject3.get("title").getAsString();
+               JsonArray jsonArray4 = jsonObject3.getAsJsonArray("names");
+               this.addCreditsLine(Component.literal(string3).withStyle(ChatFormatting.GRAY), false);
+
+               for (JsonElement jsonElement4 : jsonArray4) {
+                  String string4 = jsonElement4.getAsString();
+                  this.addCreditsLine(Component.literal("           ").append(string4).withStyle(ChatFormatting.WHITE), false);
+               }
+
+               this.addEmptyLine();
+               this.addEmptyLine();
             }
          }
       }
```

---

## 2. 数据结构变化机制与影响分析

### 2.1 结构模型演化

- **Format 14 及以前的 Schema**：
  ```json
  [
    {
      "section": "MOJANG STUDIOS",
      "titles": [
        {
          "title": "Chief Executive Officer",
          "names": [ "Jonas Mårtensson" ]
        }
      ]
    }
  ]
  ```
  在顶层章节数组（`section`）下，直接包含职位数组（`titles`）。每个职位对象包含职位名（`title`）与人员名单数组（`names`）。

- **Format 15（23w17a+）的全新 Schema**：
  ```json
  [
    {
      "section": "MOJANG STUDIOS",
      "disciplines": [
        {
          "discipline": "EXECUTIVE",
          "titles": [
            {
              "title": "Chief Executive Officer",
              "names": [ "Jonas Mårtensson" ]
            }
          ]
        }
      ]
    }
  ]
  ```
  在顶层章节（`section`）与职位名单（`titles`）之间，强制插入了一层领域/部门数组（`disciplines`）。
  每个 `discipline` 对象包含：
  - `discipline`: 领域分类名称（如 `GAME DESIGN`、`PROGRAMMING` 等）。若该字符串非空，游戏将自动渲染为黄色居中标题（`ChatFormatting.YELLOW`）并附带两个空行；
  - `titles`: 该领域下属的职位及人名列表。

### 2.2 客户端破坏性影响与运行时灾难

若旧资源包中自定义了 `assets/minecraft/texts/credits.json`（例如地图创作者名单、大型 RPG 模组包通关鸣谢等）：
在新版（1.20 / Format 15+）客户端加载该旧包时：
- `jsonObject.getAsJsonArray("disciplines")` 将直接返回 `null`；
- 紧随其后的 `for (JsonElement jsonElement2 : ...)` 会触发 **`NullPointerException`（空指针异常）**；
- 客户端在击杀末影龙进入终末之诗或从主菜单进入鸣谢界面时将直接崩溃退出，或黑屏挂起。

### 2.3 键盘交互增强（纯代码行为）

```diff
@@ -76,7 +81,9 @@
    @Override
    public boolean keyPressed(int i, int j, int k) {
-      if (i == 341 || i == 345) {
+      if (i == 265) {
+         this.direction = -1;
+      } else if (i == 341 || i == 345) {
          this.speedupModifiers.add(i);
       } else if (i == 32) {
          this.speedupActive = true;
@@ -87,6 +94,10 @@
    }
    public boolean keyReleased(int i, int j, int k) {
+      if (i == 265) {
+         this.direction = 1;
+      }
```

- 快照 23w17a 为 `WinScreen` 增加了按下 Up 键（GLFW 键码 265）向上反向回滚演职员名单的功能（松开恢复向下播放）；
- 此项变更属于游戏运行时输入逻辑，不涉及任何外部资源文件改动。

---

## 3. ViaResourcePack 迁移实现与完整性评估

### 3.1 自动迁移设计与落地（红线 12 严格合规）

经对 `WinScreen.java:199-204` 深入分析：
```java
String string2 = jsonObject2.get("discipline").getAsString();
if (StringUtils.isNotEmpty(string2)) {
   this.addCreditsLine(Component.literal(string2).withStyle(ChatFormatting.YELLOW), true);
   this.addEmptyLine();
   this.addEmptyLine();
}
```
**关键机制**：
- 当 `discipline` 的取值为**空字符串 `""`** 时，`StringUtils.isNotEmpty(string2)` 判定为 `false`，原版代码将**直接跳过**任何黄色领域标题和空行渲染，紧接着以原有的灰色/白色排版直接渲染其下属的 `titles`！
- 这意味着：如果我们将旧版每个章节中的 `titles` 数组无损包装进：
  ```json
  "disciplines": [
    {
      "discipline": "",
      "titles": <原有 titles 数组>
    }
  ]
  ```
  在新版游戏中播放时，视觉效果、字体颜色、缩进、行距与旧版**100% 严格一致**，既不伪造新版领域分类，又彻底消除了由于 `disciplines` 缺失导致的客户端 NPE 崩溃！

### 3.2 实现细节（`ClassicPackUpgrades.upgradeCredits`）

在 [ClassicPackUpgrades.java](file:///D:/Code/jsucraft/Mods/ViaResourcePack/core/src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java) 中实现自动保真迁移：
```java
            case 15:
                ClassicUnicodeFonts.apply(workspace);
                upgradeCredits(workspace);
                break;
```
1. 扫描工作区内所有 `assets/*/texts/credits.json` 资源；
2. 校验 JSON 根层为数组结构；
3. 对每个章节对象，若未包含 `"disciplines"` 且挂载了旧版 `"titles"` 列表，将其原地转换为 `"disciplines": [ { "discipline": "", "titles": ... } ]`，保留其他所有键和字段顺序；
4. 若已包含 `"disciplines"` 则保留不触碰；若 JSON 损坏则安全发出格式诊断并保留原文件。

### 3.3 评估结论

| 检查项 | 迁移前状态 | 当前实现状态 | 评估结论 |
| :--- | :--- | :--- | :--- |
| **`credits.json` 结构兼容性** | 仅发出格式警告，客户端遇旧文件报 NPE | 自动原地包装为单空领域 `disciplines`，无损渲染 | **完全修复，闭环合规** |
| **视觉呈现与行距保真度** | 未迁移无法播放 | 空 `discipline` 自动抑制空行与黄色大字，字距与旧版完全一致 | **100% 保真** |

