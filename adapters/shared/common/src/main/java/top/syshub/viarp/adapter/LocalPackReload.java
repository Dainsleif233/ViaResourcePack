package top.syshub.viarp.adapter;

import java.util.concurrent.CompletableFuture;

import net.minecraft.client.Minecraft;
import top.syshub.viarp.ViaRpLog;
import top.syshub.viarp.convert.ConversionBatch;
import top.syshub.viarp.convert.ConversionService;

/**
 * 原版选包提交的准备阶段。
 *
 * <p>在后台工作线程池中准备本地已启用包的转换产物；准备完成后回到原版重载流程。
 */
public final class LocalPackReload {

    private LocalPackReload() {
        throw new UnsupportedOperationException();
    }

    public static CompletableFuture<Void> submit(Minecraft game) {
        final ConversionService service;
        final ConversionBatch batch;
        try {
            service = ConversionService.get();
            batch = service.prepareLocalReload();
        } catch (RuntimeException | LinkageError failure) {
            ViaRpLog.error("Could not start resource pack preparation; using the vanilla reload", failure);
            return game.reloadResourcePacks();
        }
        if (batch.entries().isEmpty()) {
            return game.reloadResourcePacks();
        }
        try {
            return service.withPreparedLocalPacks(batch, game::reloadResourcePacks);
        } catch (RuntimeException | LinkageError failure) {
            ViaRpLog.error("Failed while preparing local resource packs; falling back to vanilla reload", failure);
            return game.reloadResourcePacks();
        }
    }
}
