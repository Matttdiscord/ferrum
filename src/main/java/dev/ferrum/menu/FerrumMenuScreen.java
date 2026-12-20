package dev.ferrum.menu;

import dev.ferrum.FerrumClient;
import dev.ferrum.cubic.CubicReplacement;
import dev.ferrum.sodium.SodiumIntegration;
import dev.ferrum.sodium.SodiumStats;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

public class FerrumMenuScreen extends Screen {
    private static final int PANEL_BG = 0xF0141418;
    private static final int PANEL_BORDER = 0xFF3A3A44;
    private static final int TITLE_COLOR = 0xFFFF8A3D;
    private static final int TEXT_COLOR = 0xFFD6D6DC;
    private static final int ERROR_COLOR = 0xFFFF6B6B;

    private ButtonWidget verifyButton;
    private ButtonWidget cubicButton;

    public FerrumMenuScreen() {
        super(Text.literal("Ferrum"));
    }

    private int panelWidth() {
        return Math.min(360, width - 16);
    }

    private int panelHeight() {
        return Math.min(220, height - 16);
    }

    private int panelX() {
        return (width - panelWidth()) / 2;
    }

    private int panelY() {
        return (height - panelHeight()) / 2;
    }

    @Override
    protected void init() {
        int x = panelX();
        int y = panelY();
        int width = panelWidth();
        int height = panelHeight();
        int buttonWidth = (width - 16 - 12) / 4;
        int buttonY = y + height - 24;

        verifyButton = ButtonWidget.builder(verifyText(), button -> {
            SodiumIntegration.setVerifyEnabled(!SodiumIntegration.verifyEnabled());
            button.setMessage(verifyText());
        }).dimensions(x + 8, buttonY, buttonWidth, 18).build();

        cubicButton = ButtonWidget.builder(cubicText(), button -> {
            CubicReplacement.setEnabled(!CubicReplacement.enabled());
            button.setMessage(cubicText());
        }).dimensions(x + 8 + buttonWidth + 4, buttonY, buttonWidth, 18).build();

        ButtonWidget resetButton = ButtonWidget.builder(Text.literal("Reset"), button -> {
            SodiumStats.reset();
            CubicReplacement.resetStats();
        }).dimensions(x + 8 + (buttonWidth + 4) * 2, buttonY, buttonWidth, 18).build();

        ButtonWidget closeButton = ButtonWidget.builder(Text.literal("Close"), button -> close())
                .dimensions(x + 8 + (buttonWidth + 4) * 3, buttonY, buttonWidth, 18).build();

        addDrawableChild(verifyButton);
        addDrawableChild(cubicButton);
        addDrawableChild(resetButton);
        addDrawableChild(closeButton);
    }

    private static Text verifyText() {
        return Text.literal("Verify: " + (SodiumIntegration.verifyEnabled() ? "on" : "off"));
    }

    private static Text cubicText() {
        return Text.literal("Cubic: " + (CubicReplacement.enabled() ? "on" : "off"));
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0x80000000);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int x = panelX();
        int y = panelY();
        int width = panelWidth();
        int height = panelHeight();

        context.fill(x - 1, y - 1, x + width + 1, y + height + 1, PANEL_BORDER);
        context.fill(x, y, x + width, y + height, PANEL_BG);
        context.drawCenteredTextWithShadow(textRenderer, "Ferrum " + FerrumClient.version(),
                this.width / 2, y + 8, TITLE_COLOR);

        int lineY = y + 24;
        for (String line : MenuStatus.lines()) {
            int color = isProblem(line) ? ERROR_COLOR : TEXT_COLOR;
            context.drawTextWithShadow(textRenderer, line, x + 10, lineY, color);
            lineY += 10;
        }

        super.render(context, mouseX, mouseY, delta);
    }

    private static boolean isProblem(String line) {
        if (line.contains("unavailable") || line.contains("unsupported")) {
            return true;
        }
        return line.matches(".*\\b[1-9]\\d* (fallbacks|mismatches)\\b.*");
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
