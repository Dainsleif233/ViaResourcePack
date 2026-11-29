package top.syshub.viarp.adapter.mixin.reload;

import java.util.concurrent.CompletableFuture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.resourcepacks.ResourcePackSelectScreen;

import top.syshub.viarp.adapter.LocalPackReload;

/** 拦截旧版资源包界面的「完成」按钮触发的重载。 */
@Mixin(ResourcePackSelectScreen.class)
public class SelectScreenReloadMixin {

    @Redirect(
            method = "method_19919(Lnet/minecraft/client/gui/components/Button;)V",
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
