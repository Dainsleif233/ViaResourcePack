package top.syshub.viarp.adapter.mixin.local;

import java.nio.file.Path;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import net.minecraft.server.packs.repository.PackDetector;

import top.syshub.viarp.adapter.ViaRpHooks;

/**
 * MC 26.4+ 的本地资源包拦截点。
 *
 * <p>26.4 把 {@code PackDetector.detectPackResources} 从 {@code (Path, List) -> Object}
 * 收窄成 {@code (Path) -> T}：候选列表参数被删除，检测结果直接返回。它仍是本地包
 * （资源包、数据包、世界内置包）的唯一漏斗，所以这里只改 {@code path} 参数，原版后续的
 * symlink 校验、zip/目录判定、{@code pack.mcmeta} 读取、{@code PackResources} 构造
 * 全都作用在转换后的文件上。
 *
 * <p>因为这个漏斗不区分资源包与数据包，{@link ViaRpHooks#localPack(Path)} 里用
 * 「父目录必须是客户端 resourcepacks 目录」把数据包排除掉。
 */
@Mixin(PackDetector.class)
public class PackDetectorSinglePathMixin {

    @ModifyVariable(
            method = "detectPackResources(Ljava/nio/file/Path;)Ljava/lang/Object;",
            at = @At("HEAD"),
            argsOnly = true
    )
    private Path viarp$convertLocalPack(Path path) {
        return ViaRpHooks.localPack(path);
    }
}
