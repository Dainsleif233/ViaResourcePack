package top.syshub.viarp.adapter.mixin.reload;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;

import top.syshub.viarp.adapter.LocalPackReload;
import top.syshub.viarp.adapter.ViaRpHooks;

/** 连接原版选包确认和启动时的资源包选择。 */
@Mixin(Options.class)
public class OptionsReloadMixin {

    @Shadow protected Minecraft minecraft;
    @Shadow public List<String> resourcePacks;
    @Shadow public List<String> incompatibleResourcePacks;

    @Inject(method = "loadSelectedResourcePacks(Lnet/minecraft/server/packs/repository/PackRepository;)V",
            at = @At("HEAD"))
    private void viarp$keepConvertedPacksSelected(PackRepository repository, CallbackInfo ci) {
        Path packDirectory = this.minecraft.getResourcePackDirectory();
        this.incompatibleResourcePacks.removeIf(id -> {
            if (!this.resourcePacks.contains(id)) {
                return false;
            }
            Pack pack = repository.getPack(id);
            if (pack == null && !id.startsWith("file/")) {
                pack = repository.getPack("file/" + id);
            }
            // 原版遇到已兼容的旧标记会清理它，但也跳过该包一次。只提前清理本模组的产物。
            return pack != null && pack.getPackSource() == PackSource.DEFAULT && pack.getCompatibility().isCompatible()
                    && ViaRpHooks.hasConvertedLocalPack(packDirectory, pack.getId());
        });
    }

    // 不用 @Redirect：Mixin 0.8.7 起 @Redirect.at 是数组，而 MixinExtras 0.5.3 的
    // FactoryRedirectWrapper 仍按单个注解值强转，会让整个 mixin 转换崩溃（Loader 0.18.5）。
    @WrapOperation(
            method = "updateResourcePacks(Lnet/minecraft/server/packs/repository/PackRepository;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Minecraft;reloadResourcePacks()"
                            + "Ljava/util/concurrent/CompletableFuture;"
            )
    )
    private CompletableFuture<Void> viarp$submitLocalPackReload(Minecraft game, Operation<CompletableFuture<Void>> original) {
        return LocalPackReload.submit(game);
    }
}
