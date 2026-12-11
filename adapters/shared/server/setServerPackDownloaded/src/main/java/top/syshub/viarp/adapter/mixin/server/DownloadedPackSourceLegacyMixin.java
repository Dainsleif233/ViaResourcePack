package top.syshub.viarp.adapter.mixin.server;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.resources.DownloadedPackSource;

import top.syshub.viarp.adapter.ViaRpHooks;

/**
 * MC 1.19.3 – 1.20.2 的服务器资源包拦截点。
 *
 * <p>1.19.3 把 {@code ClientPackSource} 拆成了两个类：内置包发现留在
 * {@code ClientPackSource}，服务器包搬到了新的
 * {@code net.minecraft.client.resources.DownloadedPackSource}（注意不是 1.20.3 起的
 * {@code ...resources.server.DownloadedPackSource}）。类换了名字，方法体本身几乎照搬，
 * 所以这份 mixin 与 {@link ClientPackSourceMixin} 的注入点一一对应：
 *
 * <ul>
 *   <li>{@code setServerPack(File, PackSource)} —— 替换要加载的文件；</li>
 *   <li>{@code Pattern.matcher} / {@code File.exists} / {@code checkHash} —— 让「内容哈希
 *       已有转换产物」时跳过整包重复下载。这一代的下载去重键仍是 **URL 的 SHA-1**，
 *       直到 1.20.3 换用 {@code HttpUtil.downloadFile} 才改成按内容哈希命名缓存文件。</li>
 * </ul>
 *
 * <p>详细理由见 {@link ClientPackSourceMixin} 与 {@code ServerPackShortcut} 的类注释。
 */
@Mixin(DownloadedPackSource.class)
public class DownloadedPackSourceLegacyMixin {

    @ModifyVariable(method = "setServerPack", at = @At("HEAD"), argsOnly = true)
    private File viarp$convertServerPack(File file) {
        return ViaRpHooks.serverPack(file);
    }

    // 不用 @Redirect：Mixin 0.8.7 起 @Redirect.at 是数组，而 MixinExtras 0.5.3 的
    // FactoryRedirectWrapper 仍按单个注解值强转，会让整个 mixin 转换崩溃（Loader 0.18.5）。
    @WrapOperation(
            method = "downloadAndSelectResourcePack",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/regex/Pattern;matcher(Ljava/lang/CharSequence;)"
                            + "Ljava/util/regex/Matcher;"
            )
    )
    private Matcher viarp$noteServerPackHash(Pattern pattern, CharSequence hash, Operation<Matcher> original) {
        return ViaRpHooks.noteServerPackHash(pattern, hash);
    }

    @WrapOperation(
            method = "downloadAndSelectResourcePack",
            at = @At(value = "INVOKE", target = "Ljava/io/File;exists()Z")
    )
    private boolean viarp$skipDownloadIfConverted(File file, Operation<Boolean> original) {
        return ViaRpHooks.serverPackExists(file);
    }

    @Inject(method = "checkHash", at = @At("HEAD"), cancellable = true)
    private void viarp$skipHashCheckForSubstitute(String hash, File file,
                                                  CallbackInfoReturnable<Boolean> callback) {
        if (ViaRpHooks.isServerPackSubstituted(file)) {
            callback.setReturnValue(Boolean.TRUE);
        }
    }
}
