package dev.ferrum;

import dev.ferrum.command.FerrumCommand;
import dev.ferrum.menu.FerrumMenuScreen;
import dev.ferrum.nativebridge.NativeLoader;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FerrumClient implements ClientModInitializer {
    public static final String MOD_ID = "ferrum";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static KeyBinding menuKey;

    @Override
    public void onInitializeClient() {
        NativeLoader.load();

        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.ferrum.menu",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F,
                KeyBinding.Category.MISC));

        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            while (menuKey.wasPressed()) {
                if (client.currentScreen == null) {
                    if (KeyBindingHelper.getBoundKeyOf(menuKey)
                            .equals(KeyBindingHelper.getBoundKeyOf(client.options.swapHandsKey))) {
                        client.options.swapHandsKey.wasPressed();
                    }
                    client.setScreen(new FerrumMenuScreen());
                }
            }
        });

        ClientCommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess) -> FerrumCommand.register(dispatcher)
        );

        LOGGER.info("[Ferrum] {} initialized (native: {})", version(),
                NativeLoader.isLoaded() ? "loaded" : "unavailable");
    }

    public static String version() {
        try {
            return FabricLoader.getInstance()
                    .getModContainer(MOD_ID)
                    .map(container -> container.getMetadata().getVersion().getFriendlyString())
                    .orElse("unknown");
        } catch (Throwable t) {
            return "unknown";
        }
    }
}
