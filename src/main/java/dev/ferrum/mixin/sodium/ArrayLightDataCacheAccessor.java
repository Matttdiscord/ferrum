package dev.ferrum.mixin.sodium;

import net.caffeinemc.mods.sodium.client.model.light.data.ArrayLightDataCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ArrayLightDataCache.class)
public interface ArrayLightDataCacheAccessor {
    @Accessor("light")
    int[] ferrum$light();

    @Accessor("xOffset")
    int ferrum$xOffset();

    @Accessor("yOffset")
    int ferrum$yOffset();

    @Accessor("zOffset")
    int ferrum$zOffset();
}
