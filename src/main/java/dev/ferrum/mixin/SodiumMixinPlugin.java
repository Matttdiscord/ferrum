package dev.ferrum.mixin;

import dev.ferrum.sodium.SodiumCompatibility;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class SodiumMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("ferrum");

    private boolean sodiumPresent;

    @Override
    public void onLoad(String mixinPackage) {
        String version = null;
        try {
            var loader = FabricLoader.getInstance();
            if (loader.isModLoaded("sodium")) {
                version = loader.getModContainer("sodium")
                        .map(container -> container.getMetadata().getVersion().getFriendlyString())
                        .orElse("unknown");
            }
        } catch (Throwable t) {
            version = null;
        }
        sodiumPresent = version != null && SodiumCompatibility.isSupported(version);
        if (version != null && !sodiumPresent) {
            LOGGER.warn("[Ferrum] Sodium {} is not the supported companion target "
                            + "({} for Minecraft {}); Sodium mixins are disabled and "
                            + "Sodium stays on its own Java path.",
                    version, SodiumCompatibility.REQUIRED_SODIUM_VERSION,
                    SodiumCompatibility.REQUIRED_MINECRAFT_VERSION);
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return sodiumPresent;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
