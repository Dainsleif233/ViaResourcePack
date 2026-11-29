package top.syshub.viarp.adapter.mixin.reload;

import java.util.concurrent.CompletableFuture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.OptionsScreen;

import top.syshub.viarp.adapter.LocalPackReload;

/** 拦截旧版选项界面保存资源包选择时触发的重载。 */
@Mixin(OptionsScreen.class)
public class OptionsScreenReloadMixin {

    @Redirect(
            method = "updatePackList(Lnet/minecraft/server/packs/repository/PackRepository;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Minecraft;reloadResourcePacks()"
                            + "Ljava/util/concurrent/CompletableFuture;"
            )
    )
    private CompletableFuture<Void> viarp$submitLocalPackReload(Minecraft game) {
        return LocalPackReload.submit(game);
    }
}
