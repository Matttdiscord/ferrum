package dev.ferrum.mixin.sodium;

import net.caffeinemc.mods.sodium.client.world.biome.LevelBiomeSlice;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelBiomeSlice.class)
public interface LevelBiomeSliceAccessor {
    @Accessor("biomes")
    RegistryEntry<Biome>[] ferrum$biomes();

    @Accessor("uniform")
    boolean[] ferrum$uniform();

    @Accessor("bias")
    LevelBiomeSlice.BiasMap ferrum$bias();

    @Accessor("blockX")
    int ferrum$blockX();

    @Accessor("blockY")
    int ferrum$blockY();

    @Accessor("blockZ")
    int ferrum$blockZ();
}
