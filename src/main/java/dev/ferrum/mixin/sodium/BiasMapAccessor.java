package dev.ferrum.mixin.sodium;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.biome.LevelBiomeSlice$BiasMap")
public interface BiasMapAccessor {
    @Accessor("data")
    short[] ferrum$data();
}
