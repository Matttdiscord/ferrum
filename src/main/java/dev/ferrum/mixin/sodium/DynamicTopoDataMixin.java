package dev.ferrum.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.data.DynamicTopoData;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.quad.TQuad;
import dev.ferrum.sodium.SodiumBridge;
import dev.ferrum.sodium.SodiumIntegration;
import dev.ferrum.sodium.SodiumStats;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.IntBuffer;

@Mixin(DynamicTopoData.class)
public abstract class DynamicTopoDataMixin {
    private static final int FERRUM$RADIX_THRESHOLD = 80;

    @Unique
    private static int ferrum$count(Vector3fc[] centroids, TQuad[] quads) {
        if (centroids != null) {
            return centroids.length;
        }
        return quads != null ? quads.length : 0;
    }

    @Inject(method = "distanceSortDirect", at = @At("HEAD"), cancellable = true)
    private static void ferrum$sortHead(IntBuffer indexBuffer, Vector3fc[] centroids, TQuad[] quads,
                                        Vector3fc cameraPos, CallbackInfo ci) {
        if (!SodiumIntegration.sortReady()) {
            return;
        }
        if (ferrum$count(centroids, quads) <= FERRUM$RADIX_THRESHOLD) {
            return;
        }
        try {
            if (SodiumIntegration.verifyEnabled()) {
                SodiumBridge.beginSortVerifyTimer(indexBuffer);
                return;
            }
            if (SodiumBridge.trySort(indexBuffer, centroids, quads, cameraPos)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            SodiumStats.recordSortFallback();
            SodiumIntegration.disableSort(t);
        }
    }

    @Inject(method = "distanceSortDirect", at = @At("RETURN"))
    private static void ferrum$sortReturn(IntBuffer indexBuffer, Vector3fc[] centroids, TQuad[] quads,
                                          Vector3fc cameraPos, CallbackInfo ci) {
        if (!SodiumIntegration.sortReady() || !SodiumIntegration.verifyEnabled()) {
            return;
        }
        if (ferrum$count(centroids, quads) <= FERRUM$RADIX_THRESHOLD) {
            return;
        }
        long[] elapsed = SodiumBridge.endVerifyTimer();
        if (elapsed == null) {
            return;
        }
        try {
            SodiumBridge.verifySort(indexBuffer, centroids, quads, cameraPos, elapsed[0], elapsed[1]);
        } catch (Throwable t) {
            SodiumStats.recordSortFallback();
            SodiumIntegration.disableSort(t);
        }
    }
}
