package dev.ferrum.mixin;

import dev.ferrum.cubic.CubicReplacement;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BlockStateModel;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Predicate;

@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainRenderContext")
public abstract class IndigoTerrainRenderContextMixin {
    @Redirect(
            method = "bufferModel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/render/model/BlockStateModel;emitQuads(Lnet/fabricmc/fabric/api/renderer/v1/mesh/QuadEmitter;Lnet/minecraft/world/BlockRenderView;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;Lnet/minecraft/util/math/random/Random;Ljava/util/function/Predicate;)V"
            )
    )
    private void ferrum$renderIndigo(BlockStateModel model, QuadEmitter emitter,
                                     BlockRenderView view, BlockPos pos, BlockState state,
                                     Random random, Predicate<Direction> cullTest) {
        if (!CubicReplacement.renderIndigo(model, emitter, view, pos, state, random, cullTest)) {
            model.emitQuads(emitter, view, pos, state, random, cullTest);
        }
    }
}
