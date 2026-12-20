package dev.ferrum.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.caffeinemc.mods.sodium.client.model.light.data.ArrayLightDataCache;
import net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess;
import net.caffeinemc.mods.sodium.client.model.light.smooth.SmoothLightPipeline;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.data.DynamicTopoData;
import net.caffeinemc.mods.sodium.client.util.color.BoxBlur;
import net.caffeinemc.mods.sodium.client.world.biome.LevelBiomeSlice;
import net.caffeinemc.mods.sodium.client.world.biome.LevelColorCache;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.client.render.chunk.SectionBuilder;
import net.minecraft.client.render.model.BlockStateModel;
import net.minecraft.util.math.BlockPos;
import net.minecraft.registry.entry.RegistryEntry;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class MixinConfigTest {
    private static JsonObject readConfig(String resource) throws Exception {
        try (InputStream in = MixinConfigTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "missing resource " + resource);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static Class<?> loadClientMixin(JsonObject config, String name) throws Exception {
        String pkg = config.get("package").getAsString();
        return Class.forName(pkg + "." + name);
    }

    private static byte[] classBytes(Class<?> type) throws IOException {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(resource)) {
            assertNotNull(in, "missing class bytes " + resource);
            return in.readAllBytes();
        }
    }

    private static void assertMixinTargets(Class<?> mixin, Class<?>... targets) throws IOException {
        String bytes = new String(classBytes(mixin), StandardCharsets.ISO_8859_1);
        assertTrue(bytes.contains("Lorg/spongepowered/asm/mixin/Mixin;"),
                mixin.getName() + " is missing the @Mixin annotation");
        for (Class<?> target : targets) {
            String internal = target.getName().replace('.', '/');
            boolean referenced = bytes.contains("L" + internal + ";")
                    || bytes.contains(target.getName())
                    || bytes.contains(internal);
            assertTrue(referenced, mixin.getName() + " does not reference target " + target.getName());
        }
    }

    private static void assertField(Class<?> owner, String name, Class<?> type) {
        try {
            Field field = owner.getDeclaredField(name);
            assertEquals(type, field.getType(), owner.getSimpleName() + "." + name + " type changed");
        } catch (NoSuchFieldException e) {
            fail("missing field " + owner.getName() + "." + name);
        }
    }

    private static void assertMethod(Class<?> owner, String name, int parameterCount) {
        boolean found = Arrays.stream(owner.getDeclaredMethods())
                .anyMatch(m -> m.getName().equals(name) && m.getParameterCount() == parameterCount);
        assertTrue(found, "missing method " + owner.getName() + "." + name + "/" + parameterCount);
    }

    private static void assertAccessor(Class<?> accessor, String methodName, String fieldName) throws Exception {
        Method method = Arrays.stream(accessor.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow(() -> new NoSuchMethodException(accessor.getName() + "." + methodName));
        Accessor annotation = method.getAnnotation(Accessor.class);
        assertNotNull(annotation, methodName + " must be an @Accessor");
        assertEquals(fieldName, annotation.value(), methodName + " must target field " + fieldName);
    }

    @Test
    void configsListExistingAnnotatedMixinClasses() throws Exception {
        JsonObject base = readConfig("/ferrum.mixins.json");
        JsonObject sodium = readConfig("/ferrum.sodium.mixins.json");

        assertEquals("dev.ferrum.mixin", base.get("package").getAsString());
        assertEquals("JAVA_21", base.get("compatibilityLevel").getAsString());
        JsonArray baseClient = base.getAsJsonArray("client");
        assertEquals(2, baseClient.size(), "unexpected base client mixin list");
        boolean sawSection = false;
        boolean sawIndigo = false;
        for (var element : baseClient) {
            String name = element.getAsString();
            Class<?> mixin = loadClientMixin(base, name);
            if (name.equals("SectionBuilderMixin")) {
                sawSection = true;
                assertMixinTargets(mixin, SectionBuilder.class);
            } else if (name.equals("IndigoTerrainRenderContextMixin")) {
                sawIndigo = true;
                assertNotNull(mixin);
                String bytes = new String(classBytes(mixin), StandardCharsets.ISO_8859_1);
                assertTrue(bytes.contains("net/fabricmc/fabric/impl/client/indigo/renderer/render/TerrainRenderContext")
                                || bytes.contains("net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainRenderContext"),
                        "Indigo mixin target changed");
                assertTrue(bytes.contains("emitQuads"), "Indigo mixin redirect target changed");
            } else {
                fail("unexpected base client mixin " + name);
            }
        }
        assertTrue(sawSection && sawIndigo, "missing base client mixins: " + baseClient);

        assertEquals("dev.ferrum.mixin.sodium", sodium.get("package").getAsString());
        assertEquals("JAVA_21", sodium.get("compatibilityLevel").getAsString());
        assertEquals("dev.ferrum.mixin.SodiumMixinPlugin", sodium.get("plugin").getAsString());
        JsonArray client = sodium.getAsJsonArray("client");
        assertEquals(7, client.size(), "unexpected Sodium mixin list");
        for (var element : client) {
            Class<?> mixin = loadClientMixin(sodium, element.getAsString());
            assertNotNull(mixin);
            assertDoesNotThrow(() -> classBytes(mixin));
        }
        assertMixinTargets(Class.forName("dev.ferrum.mixin.sodium.LevelColorCacheMixin"), LevelColorCache.class);
        assertMixinTargets(Class.forName("dev.ferrum.mixin.sodium.DynamicTopoDataMixin"), DynamicTopoData.class);
        assertMixinTargets(Class.forName("dev.ferrum.mixin.sodium.SmoothLightPipelineMixin"), SmoothLightPipeline.class);
        assertMixinTargets(Class.forName("dev.ferrum.mixin.sodium.LevelBiomeSliceAccessor"), LevelBiomeSlice.class);
        assertMixinTargets(Class.forName("dev.ferrum.mixin.sodium.BiasMapAccessor"), LevelBiomeSlice.BiasMap.class);
        assertMixinTargets(Class.forName("dev.ferrum.mixin.sodium.ColorSliceAccessor"),
                Class.forName("net.caffeinemc.mods.sodium.client.world.biome.LevelColorCache$Slice"));
        assertMixinTargets(Class.forName("dev.ferrum.mixin.sodium.ArrayLightDataCacheAccessor"), ArrayLightDataCache.class);
    }

    @Test
    void sodiumPluginAppliesMixinsOnlyWhenSodiumIsPresent() throws Exception {
        Class<?> pluginClass = Class.forName("dev.ferrum.mixin.SodiumMixinPlugin");
        assertTrue(IMixinConfigPlugin.class.isAssignableFrom(pluginClass));
        IMixinConfigPlugin plugin = (IMixinConfigPlugin) pluginClass.getDeclaredConstructor().newInstance();
        assertFalse(plugin.shouldApplyMixin("net.minecraft.client.MinecraftClient",
                "dev.ferrum.mixin.sodium.SmoothLightPipelineMixin"));
        assertNull(plugin.getMixins());

        Field sodiumPresent = pluginClass.getDeclaredField("sodiumPresent");
        sodiumPresent.setAccessible(true);
        sodiumPresent.setBoolean(plugin, true);
        assertTrue(plugin.shouldApplyMixin("net.caffeinemc.mods.sodium.client.model.light.smooth.SmoothLightPipeline",
                "dev.ferrum.mixin.sodium.SmoothLightPipelineMixin"));
    }

    @Test
    void accessorTargetsAndFieldsExistInSodium() throws Exception {
        assertMixinTargets(Class.forName("dev.ferrum.mixin.sodium.ArrayLightDataCacheAccessor"), ArrayLightDataCache.class);
        assertField(ArrayLightDataCache.class, "light", int[].class);
        assertField(ArrayLightDataCache.class, "xOffset", int.class);
        assertField(ArrayLightDataCache.class, "yOffset", int.class);
        assertField(ArrayLightDataCache.class, "zOffset", int.class);
        Class<?> arrayAccessor = Class.forName("dev.ferrum.mixin.sodium.ArrayLightDataCacheAccessor");
        assertAccessor(arrayAccessor, "ferrum$light", "light");
        assertAccessor(arrayAccessor, "ferrum$xOffset", "xOffset");
        assertAccessor(arrayAccessor, "ferrum$yOffset", "yOffset");
        assertAccessor(arrayAccessor, "ferrum$zOffset", "zOffset");

        Class<?> biasAccessor = Class.forName("dev.ferrum.mixin.sodium.BiasMapAccessor");
        assertMixinTargets(biasAccessor, LevelBiomeSlice.BiasMap.class);
        assertField(LevelBiomeSlice.BiasMap.class, "data", short[].class);
        assertAccessor(biasAccessor, "ferrum$data", "data");

        Class<?> biomeAccessor = Class.forName("dev.ferrum.mixin.sodium.LevelBiomeSliceAccessor");
        assertMixinTargets(biomeAccessor, LevelBiomeSlice.class);
        assertField(LevelBiomeSlice.class, "biomes", RegistryEntry[].class);
        assertField(LevelBiomeSlice.class, "uniform", boolean[].class);
        assertField(LevelBiomeSlice.class, "bias", LevelBiomeSlice.BiasMap.class);
        assertField(LevelBiomeSlice.class, "blockX", int.class);
        assertField(LevelBiomeSlice.class, "blockY", int.class);
        assertField(LevelBiomeSlice.class, "blockZ", int.class);
        assertAccessor(biomeAccessor, "ferrum$biomes", "biomes");
        assertAccessor(biomeAccessor, "ferrum$uniform", "uniform");
        assertAccessor(biomeAccessor, "ferrum$bias", "bias");
        assertAccessor(biomeAccessor, "ferrum$blockX", "blockX");
        assertAccessor(biomeAccessor, "ferrum$blockY", "blockY");
        assertAccessor(biomeAccessor, "ferrum$blockZ", "blockZ");

        Class<?> slice = Class.forName("net.caffeinemc.mods.sodium.client.world.biome.LevelColorCache$Slice");
        Class<?> sliceAccessor = Class.forName("dev.ferrum.mixin.sodium.ColorSliceAccessor");
        assertMixinTargets(sliceAccessor, slice);
        assertField(slice, "buffer", BoxBlur.ColorBuffer.class);
        assertField(slice, "lastPopulateStamp", long.class);
        assertAccessor(sliceAccessor, "ferrum$buffer", "buffer");
        assertAccessor(sliceAccessor, "ferrum$setLastPopulateStamp", "lastPopulateStamp");
    }

    @Test
    void shadowedFieldsAndInjectedMethodsExistInSodium() {
        assertField(LevelColorCache.class, "biomeData", LevelBiomeSlice.class);
        assertField(LevelColorCache.class, "populateStamp", long.class);
        assertField(LevelColorCache.class, "blendRadius", int.class);
        for (String name : new String[]{"minBlockX", "minBlockY", "minBlockZ",
                "maxBlockX", "maxBlockY", "maxBlockZ"}) {
            assertField(LevelColorCache.class, name, int.class);
        }
        assertMethod(LevelColorCache.class, "updateColorBuffers", 3);

        assertField(SmoothLightPipeline.class, "lightCache", LightDataAccess.class);
        assertMethod(SmoothLightPipeline.class, "calculate", 7);

        assertMethod(DynamicTopoData.class, "distanceSortDirect", 4);
        assertMethod(SectionBuilder.class, "build", 4);
    }

    @Test
    void indigoMixinTargetsTheBufferModelMethodAndEmitQuadsCall() throws Exception {
        Class<?> indigo = Class.forName(
                "net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainRenderContext");
        Method bufferModel = indigo.getDeclaredMethod(
                "bufferModel", BlockStateModel.class, net.minecraft.block.BlockState.class, BlockPos.class);
        assertNotNull(bufferModel);
        String targetBytes = new String(indigo.getResourceAsStream("TerrainRenderContext.class").readAllBytes(),
                StandardCharsets.ISO_8859_1);
        assertTrue(targetBytes.contains("bufferModel"));
        assertTrue(targetBytes.contains("emitQuads"));
        Class<?> mixin = Class.forName("dev.ferrum.mixin.IndigoTerrainRenderContextMixin");
        String bytes = new String(classBytes(mixin), StandardCharsets.ISO_8859_1);
        assertTrue(bytes.contains("Lorg/spongepowered/asm/mixin/injection/Redirect;"));
        assertTrue(bytes.contains("Lnet/minecraft/client/render/model/BlockStateModel;emitQuads"));
        assertTrue(bytes.contains("ferrum$renderIndigo"));
    }

    @Test
    void sectionBuilderMixinRedirectsTheRenderBlockCallDescriptor() throws Exception {
        Class<?> mixin = Class.forName("dev.ferrum.mixin.SectionBuilderMixin");
        String bytes = new String(classBytes(mixin), StandardCharsets.ISO_8859_1);

        Method renderBlock = Arrays.stream(BlockRenderManager.class.getDeclaredMethods())
                .filter(m -> m.getName().equals("renderBlock"))
                .findFirst()
                .orElseThrow(() -> new NoSuchMethodException("BlockRenderManager.renderBlock"));
        String descriptor = MethodType.methodType(renderBlock.getReturnType(), renderBlock.getParameterTypes())
                .toMethodDescriptorString();
        String target = "Lnet/minecraft/client/render/block/BlockRenderManager;renderBlock" + descriptor;
        assertTrue(bytes.contains(target),
                "SectionBuilderMixin redirect target does not match BlockRenderManager.renderBlock: " + target);
        assertTrue(bytes.contains("Lorg/spongepowered/asm/mixin/injection/Redirect;"),
                "SectionBuilderMixin must keep its @Redirect annotation");
        assertTrue(bytes.contains("ferrum$renderBlock"), "redirect handler method is missing");
    }
}
