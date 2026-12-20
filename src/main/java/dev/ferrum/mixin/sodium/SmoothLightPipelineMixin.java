package dev.ferrum.mixin.sodium;

import dev.ferrum.sodium.SodiumBridge;
import dev.ferrum.sodium.SodiumIntegration;
import dev.ferrum.sodium.SodiumStats;
import net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess;
import net.caffeinemc.mods.sodium.client.model.light.data.QuadLightData;
import net.caffeinemc.mods.sodium.client.model.light.smooth.SmoothLightPipeline;
import net.caffeinemc.mods.sodium.client.model.quad.ModelQuadView;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SmoothLightPipeline.class)
public abstract class SmoothLightPipelineMixin {
    private static final int FLAG_PARTIAL = 1;
    private static final int FLAG_PARALLEL = 2;
    private static final int FLAG_ALIGNED = 4;

    @Shadow
    @Final
    private LightDataAccess lightCache;

    @Unique
    private SodiumBridge.ThreadState ferrum$lightState;

    @Unique
    private boolean ferrum$isAlignedFullFace(ModelQuadView quad, BlockPos pos) {
        int flags = quad.getFlags();
        boolean aligned = (flags & FLAG_ALIGNED) != 0
                || ((flags & FLAG_PARALLEL) != 0 && LightDataAccess.unpackFC(this.lightCache.get(pos)));
        return aligned && (flags & FLAG_PARTIAL) == 0;
    }

    @Inject(method = "calculate", at = @At("HEAD"), cancellable = true)
    private void ferrum$lightHead(ModelQuadView quad, BlockPos pos, QuadLightData out,
                                  Direction cullFace, Direction lightFace, boolean shade, boolean enhanced,
                                  CallbackInfo ci) {
        SodiumBridge.ThreadState state = this.ferrum$lightState;
        if (state == null) {
            state = this.ferrum$lightState = SodiumBridge.threadState();
        }
        SodiumBridge.clearLightFacePending(state);
        if (!this.ferrum$isAlignedFullFace(quad, pos)) {
            return;
        }
        if (!SodiumIntegration.lightReady()) {
            if (SodiumIntegration.present()) {
                SodiumBridge.onLightJavaHead(state);
            }
            return;
        }
        if (SodiumIntegration.verifyEnabled()) {
            SodiumBridge.markLightVerify(state);
            if (SodiumIntegration.present()) {
                SodiumBridge.onLightJavaHead(state);
            }
            return;
        }
        try {
            if (SodiumBridge.tryLight(state, this.lightCache, pos, lightFace, shade, out)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            SodiumBridge.resetLightBatch(state);
            SodiumStats.recordLightFallback();
            SodiumIntegration.disableLight(t);
        }
    }

    @Inject(method = "calculate", at = @At("RETURN"))
    private void ferrum$lightReturn(ModelQuadView quad, BlockPos pos, QuadLightData out,
                                    Direction cullFace, Direction lightFace, boolean shade, boolean enhanced,
                                    CallbackInfo ci) {
        SodiumBridge.ThreadState state = this.ferrum$lightState;
        if (!SodiumIntegration.lightReady()) {
            if (SodiumIntegration.present()) {
                if (state != null) {
                    SodiumBridge.onLightJavaReturn(state);
                } else {
                    SodiumBridge.onLightJavaReturn();
                }
            }
            return;
        }
        if (!SodiumIntegration.verifyEnabled()) {
            return;
        }
        long javaWall = -1L;
        if (SodiumIntegration.present()) {
            if (state != null) {
                javaWall = SodiumBridge.onLightJavaReturn(state);
            } else {
                SodiumBridge.onLightJavaReturn();
            }
        }
        try {
            SodiumBridge.verifyLight(this.lightCache, pos, lightFace, shade, out, javaWall);
        } catch (Throwable t) {
            SodiumStats.recordLightFallback();
            SodiumIntegration.disableLight(t);
        }
    }
}
