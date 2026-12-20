package dev.ferrum.mixin;

import com.mojang.blaze3d.systems.VertexSorter;
import dev.ferrum.cubic.CubicReplacement;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.client.render.chunk.BlockBufferAllocatorStorage;
import net.minecraft.client.render.chunk.ChunkRendererRegion;
import net.minecraft.client.render.chunk.SectionBuilder;
import net.minecraft.client.render.model.BlockModelPart;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(SectionBuilder.class)
public abstract class SectionBuilderMixin {
    @Inject(method = "build", at = @At("HEAD"))
    private void ferrum$beginBuild(ChunkSectionPos pos, ChunkRendererRegion region, VertexSorter sorter,
                                   BlockBufferAllocatorStorage storage,
                                   CallbackInfoReturnable<SectionBuilder.RenderData> cir) {
        CubicReplacement.beginSection(region, pos);
    }

    @Redirect(
            method = "build",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/render/block/BlockRenderManager;renderBlock(Lnet/minecraft/block/BlockState;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/BlockRenderView;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;ZLjava/util/List;)V"
            )
    )
    private void ferrum$renderBlock(BlockRenderManager manager, BlockState state, BlockPos pos,
                                    BlockRenderView world, MatrixStack matrices,
                                    VertexConsumer vertexConsumer, boolean cull,
                                    List<BlockModelPart> parts) {
        CubicReplacement.renderBlock(manager, state, pos, world, matrices,
                vertexConsumer, cull, parts);
    }

    @Inject(method = "build", at = @At("RETURN"))
    private void ferrum$endBuild(ChunkSectionPos pos, ChunkRendererRegion region, VertexSorter sorter,
                                 BlockBufferAllocatorStorage storage,
                                 CallbackInfoReturnable<SectionBuilder.RenderData> cir) {
        CubicReplacement.endSection();
    }
}
