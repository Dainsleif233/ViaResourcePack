package top.syshub.viarp.adapter.mixin.reload;

import java.util.concurrent.CompletableFuture;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.resourcepacks.ResourcePackSelectScreen;

import top.syshub.viarp.adapter.LocalPackReload;

/** 拦截旧版资源包界面的「完成」按钮触发的重载。 */
@Mixin(ResourcePackSelectScreen.class)
public class SelectScreenReloadMixin {

    // 不用 @Redirect：Mixin 0.8.7 起 @Redirect.at 是数组，而 MixinExtras 0.5.3 的
    // FactoryRedirectWrapper 仍按单个注解值强转，会让整个 mixin 转换崩溃（Loader 0.18.5）。
    @WrapOperation(
            method = "method_19919(Lnet/minecraft/client/gui/components/Button;)V",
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
