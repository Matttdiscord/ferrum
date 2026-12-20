package dev.ferrum.menu;

import dev.ferrum.cubic.CubicReplacement;
import dev.ferrum.nativebridge.NativeLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MenuStatusTest {
    @BeforeAll
    static void loadNative() {
        NativeLoader.load();
    }

    @AfterEach
    void resetCubic() {
        CubicReplacement.setEnabled(false);
        CubicReplacement.endSection();
        CubicReplacement.resetStats();
    }

    @Test
    void reportsNativeSodiumAndCubicState() {
        List<String> lines = MenuStatus.lines();
        assertTrue(lines.stream().anyMatch(line -> line.startsWith("Rust: ferrum-native")), lines.toString());
        assertTrue(lines.contains("Sodium: not installed"), lines.toString());
        assertTrue(lines.contains("Cubic: off, 0 sections, 0 fallbacks"), lines.toString());

        CubicReplacement.setEnabled(true);
        assertTrue(MenuStatus.lines().contains("Cubic: on, 0 sections, 0 fallbacks"));
    }

    @Test
    void staysFreeOfNullsAndControlCharacters() {
        for (String line : MenuStatus.lines()) {
            assertFalse(line == null || line.isBlank());
            assertFalse(line.contains("\n"));
        }
    }
}
