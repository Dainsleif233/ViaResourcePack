/*
 * ViaResourcePack — automatic resource pack version conversion for Fabric clients.
 * Copyright (C) 2026 Dainsleif
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package top.syshub.viarp.convert.classic;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;

/**
 * 1.8.9→1.9 动态道具迁移：
 * 1. 拆分旧版原版布局的 clock.png / compass.png 纵向帧条为独立编号散图；
 * 2. 若包内提供了自定义 clock.json / compass.json 根模型，为其注入 65/33 阶 overrides 并生成各子帧模型。
 */
final class ClassicClockTextures {

    private static final String ASSETS = "assets/minecraft/";
    private static final String MODELS = ASSETS + "models/item/";
    private static final String TEXTURES = ASSETS + "textures/items/";
    private static final String FLAT_TEXTURES = ASSETS + "textures/item/";
    private static final String JSON_SPACE = "[ \t\r\n]*";
    // 仅接受已经逐帧验证的原版侧车形状，拒绝调序、时长、采样及其他未知字段。
    private static final Pattern DEFAULT_ANIMATION = Pattern.compile(JSON_SPACE + "\\{" + JSON_SPACE
            + "\"animation\"" + JSON_SPACE + ":" + JSON_SPACE + "\\{" + JSON_SPACE + "\\}" + JSON_SPACE + "\\}" + JSON_SPACE);

    private ClassicClockTextures() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        Set<String> files = new HashSet<String>(workspace.files());
        Set<String> foldedFiles = workspace.foldedFiles();
        split(workspace, files, foldedFiles, "clock", 64);
        split(workspace, files, foldedFiles, "compass", 32);
        upgradeCustomModel(workspace, "clock", 64, "time");
        upgradeCustomModel(workspace, "compass", 32, "angle");
    }

    private static void split(UpgradeWorkspace workspace, Set<String> files, Set<String> foldedFiles,
                              String item, int frameCount) throws IOException {
        String source = TEXTURES + item + ".png";
        if (!files.contains(source)) {
            return;
        }
        String metadata = source + ".mcmeta";
        if (workspace.isPresent(foldedFiles, metadata)
                && (!files.contains(metadata) || !hasDefaultAnimation(workspace.path(metadata)))) {
            warn(workspace, source, "侧车不符合默认动画，未拆旧帧条");
            return;
        }
        for (int frame = 0; frame < frameCount; frame++) {
            String name = frameName(item, frame);
            if (workspace.isPresent(foldedFiles, TEXTURES + name + ".png")
                    || workspace.isPresent(foldedFiles, TEXTURES + name + ".png.mcmeta")
                    || workspace.isPresent(foldedFiles, FLAT_TEXTURES + name + ".png")
                    || workspace.isPresent(foldedFiles, FLAT_TEXTURES + name + ".png.mcmeta")) {
                warn(workspace, source, "编号帧或其侧车已存在，保留已有资源且不与旧帧条混用");
                return;
            }
        }
        BufferedImage strip;
        try {
            strip = UpgradePng.scaledSheet(workspace.path(source), 16, 16 * frameCount);
        } catch (IOException failure) {
            warn(workspace, source, "旧帧条不能按标准布局读取（" + failure.getMessage() + "），未拆图");
            return;
        }
        // 两端原版制品的 RGBA 逐帧匹配：第 i 个方帧对应编号 i，无需重排。保留旧图和侧车供其他引用使用。
        int size = strip.getWidth();
        for (int frame = 0; frame < frameCount; frame++) {
            Path target = workspace.path(TEXTURES + frameName(item, frame) + ".png");
            UpgradePng.writeNew(target, strip.getSubimage(0, frame * size, size, size));
        }
    }

    private static void upgradeCustomModel(UpgradeWorkspace workspace, String item, int frameCount, String predicate)
            throws IOException {
        String modelFile = MODELS + item + ".json";
        if (!workspace.hasFile(modelFile)) {
            return;
        }
        Map<String, Object> rootModel = workspace.readObject(modelFile, "格式 2");
        if (rootModel == null) {
            return;
        }
        boolean changed = false;
        Object parent = rootModel.get("parent");
        if (("builtin/" + item).equals(parent) || ("minecraft:builtin/" + item).equals(parent)
                || "builtin/generated".equals(parent) || "minecraft:builtin/generated".equals(parent)) {
            rootModel.put("parent", "item/generated");
            changed = true;
        }
        if (!rootModel.containsKey("overrides")) {
            List<Object> overrides = new ArrayList<Object>();
            double denom = 2.0 * frameCount;
            // 第 0 帧基准阈值 0.0 -> 指向 item/item_00
            overrides.add(makeOverride(predicate, 0.0, "item/" + frameName(item, 0)));
            // 中间各帧：(2*i - 1) / (2 * frameCount)
            for (int i = 1; i < frameCount; i++) {
                double threshold = (2 * i - 1) / denom;
                overrides.add(makeOverride(predicate, threshold, "item/" + frameName(item, i)));
            }
            // 末尾环绕阈值：(2 * frameCount - 1) / (2 * frameCount) 回退至第 0 帧
            double finalThreshold = (2 * frameCount - 1) / denom;
            overrides.add(makeOverride(predicate, finalThreshold, "item/" + frameName(item, 0)));
            rootModel.put("overrides", overrides);
            changed = true;
        }
        if (changed) {
            workspace.writeText(modelFile, Json.write(rootModel));
        }

        // 若缺少子帧模型文件，按父模型 item/item 派生各帧模型
        for (int i = 0; i < frameCount; i++) {
            String frame = frameName(item, i);
            String childPath = MODELS + frame + ".json";
            if (!workspace.hasFile(childPath)) {
                Map<String, Object> child = new LinkedHashMap<String, Object>();
                child.put("parent", "item/" + item);
                Map<String, Object> textures = new LinkedHashMap<String, Object>();
                textures.put("layer0", "items/" + frame);
                child.put("textures", textures);
                workspace.writeNewText(childPath, Json.write(child));
            }
        }
    }

    private static Map<String, Object> makeOverride(String predicate, double threshold, String model) {
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        Map<String, Object> pred = new LinkedHashMap<String, Object>();
        pred.put(predicate, threshold);
        entry.put("predicate", pred);
        entry.put("model", model);
        return entry;
    }

    private static boolean hasDefaultAnimation(Path path) throws IOException {
        return Files.size(path) <= 4096
                && DEFAULT_ANIMATION.matcher(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).matches();
    }

    private static String frameName(String item, int frame) {
        return item + (frame < 10 ? "_0" : "_") + frame;
    }

    private static void warn(UpgradeWorkspace workspace, String source, String reason) {
        workspace.warn("格式 2 [" + source + "] " + reason);
    }
}
