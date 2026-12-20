package dev.ferrum.mixin.sodium;

import net.caffeinemc.mods.sodium.client.util.color.BoxBlur;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.biome.LevelColorCache$Slice")
public interface ColorSliceAccessor {
    @Accessor("buffer")
    BoxBlur.ColorBuffer ferrum$buffer();

    @Accessor("lastPopulateStamp")
    void ferrum$setLastPopulateStamp(long stamp);
}
