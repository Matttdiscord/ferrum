package dev.ferrum.mixin.sodium;

import net.caffeinemc.mods.sodium.client.util.color.BoxBlur;
import net.caffeinemc.mods.sodium.client.world.biome.LevelBiomeSlice;
import net.caffeinemc.mods.sodium.client.world.biome.LevelColorCache;
import net.minecraft.world.biome.ColorResolver;
import dev.ferrum.sodium.SodiumBridge;
import dev.ferrum.sodium.SodiumIntegration;
import dev.ferrum.sodium.SodiumStats;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelColorCache.class)
public abstract class LevelColorCacheMixin {
    @Shadow
    private LevelBiomeSlice biomeData;

    @Shadow
    private long populateStamp;

    @Shadow
    private int blendRadius;

    @Shadow
    private int minBlockX;

    @Shadow
    private int minBlockY;

    @Shadow
    private int minBlockZ;

    @Shadow
    private int maxBlockX;

    @Shadow
    private int maxBlockY;

    @Shadow
    private int maxBlockZ;

    @Unique
    private boolean ferrum$ensureSnapshot() {
        try {
            LevelBiomeSliceAccessor slice = (LevelBiomeSliceAccessor) (Object) this.biomeData;
            LevelBiomeSlice.BiasMap bias = slice.ferrum$bias();
            short[] biasData = bias == null ? null : ((BiasMapAccessor) bias).ferrum$data();
            return SodiumBridge.ensureColorSnapshot(this, this.populateStamp,
                    slice.ferrum$biomes(), slice.ferrum$uniform(), biasData,
                    slice.ferrum$blockX(), slice.ferrum$blockY(), slice.ferrum$blockZ(),
                    this.minBlockX, this.minBlockY, this.minBlockZ,
                    this.maxBlockX, this.maxBlockY, this.maxBlockZ,
                    this.blendRadius);
        } catch (Throwable t) {
            SodiumStats.recordColorFallback();
            SodiumIntegration.disableColor(t);
            return false;
        }
    }

    @Inject(method = "updateColorBuffers", at = @At("HEAD"), cancellable = true)
    private void ferrum$colorHead(int relY, ColorResolver resolver, @Coerce Object sliceObj, CallbackInfo ci) {
        if (!SodiumIntegration.colorReady()) {
            return;
        }
        if (SodiumIntegration.verifyEnabled()) {
            this.ferrum$ensureSnapshot();
            SodiumBridge.beginVerifyTimer();
            return;
        }
        try {
            if (!this.ferrum$ensureSnapshot()) {
                return;
            }
            ColorSliceAccessor slice = (ColorSliceAccessor) sliceObj;
            BoxBlur.ColorBuffer buffer = slice.ferrum$buffer();
            if (buffer == null || buffer.data == null) {
                return;
            }
            if (SodiumBridge.tryFillColor(relY, resolver, buffer.data)) {
                slice.ferrum$setLastPopulateStamp(this.populateStamp);
                ci.cancel();
            }
        } catch (Throwable t) {
            SodiumStats.recordColorFallback();
            SodiumIntegration.disableColor(t);
        }
    }

    @Inject(method = "updateColorBuffers", at = @At("RETURN"))
    private void ferrum$colorReturn(int relY, ColorResolver resolver, @Coerce Object sliceObj, CallbackInfo ci) {
        if (!SodiumIntegration.colorReady() || !SodiumIntegration.verifyEnabled()) {
            return;
        }
        long[] elapsed = SodiumBridge.endVerifyTimer();
        if (elapsed == null) {
            return;
        }
        try {
            if (!this.ferrum$ensureSnapshot()) {
                return;
            }
            ColorSliceAccessor slice = (ColorSliceAccessor) sliceObj;
            BoxBlur.ColorBuffer buffer = slice.ferrum$buffer();
            if (buffer == null || buffer.data == null) {
                return;
            }
            SodiumBridge.verifyColor(relY, resolver, buffer.data, elapsed[0], elapsed[1]);
        } catch (Throwable t) {
            SodiumStats.recordColorFallback();
            SodiumIntegration.disableColor(t);
        }
    }
}
