package dev.ferrum.sodium;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SodiumCompatibilityTest {

    @Test
    void acceptsTheSupportedVersionWithAndWithoutBuildMetadata() {
        assertTrue(SodiumCompatibility.isSupported("0.8.15"));
        assertTrue(SodiumCompatibility.isSupported("0.8.15+mc1.21.11"));
        assertTrue(SodiumCompatibility.isSupported(" 0.8.15+mc1.21.11-extra "));
        assertTrue(SodiumCompatibility.isSupported("0.8.15+mc1.21.11+build.2"));
    }

    @Test
    void rejectsOtherSodiumOrMinecraftVersionsAndMalformedMetadata() {
        assertFalse(SodiumCompatibility.isSupported(null));
        assertFalse(SodiumCompatibility.isSupported(""));
        assertFalse(SodiumCompatibility.isSupported("   "));
        assertFalse(SodiumCompatibility.isSupported("0.8.14"));
        assertFalse(SodiumCompatibility.isSupported("0.8.16"));
        assertFalse(SodiumCompatibility.isSupported("1.0.0"));
        assertFalse(SodiumCompatibility.isSupported("0.8.15+"));
        assertFalse(SodiumCompatibility.isSupported("0.8.15+mc1.21.10"));
        assertFalse(SodiumCompatibility.isSupported("0.8.15+mc1.21.110"));
        assertFalse(SodiumCompatibility.isSupported("0.8.15+mc1.21.11.1"));
        assertFalse(SodiumCompatibility.isSupported("0.8.15+forge"));
    }
}
