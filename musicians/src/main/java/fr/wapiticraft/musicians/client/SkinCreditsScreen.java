package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.MusicianConversation;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Scrollable, source-linked display of every validated credit for a community skin. */
public final class SkinCreditsScreen extends Screen {
    private static final int PANEL_WIDTH = 360;
    private static final int PANEL_HEIGHT = 250;
    private static final int ROW_HEIGHT = 24;
    private final Screen parent;
    private final List<Credit> credits;
    private final String skinName;
    private final boolean attributionDataInvalid;
    private int scroll;

    private SkinCreditsScreen(Screen parent, MusicianConversation.View view) {
        super(Component.translatable("screen.wapiticraft_musicians.skin_credits.title"));
        this.parent = parent;
        this.skinName = view.skinName();
        ParsedCredits parsed = parseCredits(view);
        this.credits = parsed.credits();
        this.attributionDataInvalid = parsed.invalid();
    }

    public static void open(Screen parent, MusicianConversation.View view) {
        Minecraft.getInstance().setScreen(new SkinCreditsScreen(parent, view));
    }

    private static ParsedCredits parseCredits(MusicianConversation.View view) {
        List<Credit> result = new ArrayList<>();
        if (view.skinProvider().equals("skinrender")) {
            if (view.skinCreditName().matches("[A-Za-z0-9_]{1,16}") && isHttps(view.skinPage()))
                return new ParsedCredits(List.of(new Credit(view.skinCreditName(), "", view.skinPage(), true, true)), false);
            return new ParsedCredits(List.of(), true);
        }
        if (!view.skinCreditName().isBlank() && !view.skinLicense().isBlank() && isHttps(view.skinPage()))
            result.add(new Credit(view.skinCreditName(), view.skinLicense(), view.skinPage(), true, false));
        try {
            var parsed = com.google.gson.JsonParser.parseString(view.skinAttributions());
            if (!parsed.isJsonArray()) return new ParsedCredits(List.of(), true);
            for (var element : parsed.getAsJsonArray()) {
                if (!element.isJsonObject()) return new ParsedCredits(List.of(), true);
                var item = element.getAsJsonObject();
                String author = item.has("author") && item.get("author").isJsonPrimitive() ? item.get("author").getAsString() : "";
                String license = item.has("license") && item.get("license").isJsonPrimitive() ? item.get("license").getAsString() : "";
                String source = item.has("sourceUrl") && item.get("sourceUrl").isJsonPrimitive() ? item.get("sourceUrl").getAsString() : "";
                if (author.isBlank() || license.isBlank() || !isHttps(source) || result.size() >= 9)
                    return new ParsedCredits(List.of(), true);
                result.add(new Credit(author, license, source, false, false));
            }
            return new ParsedCredits(List.copyOf(result), false);
        } catch (RuntimeException invalid) {
            return new ParsedCredits(List.of(), true);
        }
    }

    private static boolean isHttps(String value) {
        if (value == null || value.isBlank()) return false;
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (IllegalArgumentException invalid) { return false; }
    }

    @Override protected void init() {
        int top = panelTop();
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(width / 2 - 50, top + 218, 100, 20).build());
    }

    private int panelTop() { return Math.max(8, (height - PANEL_HEIGHT) / 2); }
    private int listTop() { return panelTop() + (attributionDataInvalid ? 62 : 47); }
    private int visibleRows() { return Math.max(1, (panelTop() + 204 - listTop()) / ROW_HEIGHT); }
    private int maxScroll() { return Math.max(0, credits.size() - visibleRows()); }

    @Override public void onClose() { Minecraft.getInstance().setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        int left = width / 2 - PANEL_WIDTH / 2;
        int top = panelTop();
        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xFF202024);
        graphics.renderOutline(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFF8B8B8B);
        graphics.drawCenteredString(font, title, width / 2, top + 8, 0xFFF5D58A);
        graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_musicians.skin_credits.skin", skinName), width / 2, top + 24, 0xFFD8D8D8);
        graphics.drawString(font, Component.translatable("screen.wapiticraft_musicians.skin_credits.scroll_hint"), left + 14, top + 36, 0xFFAAAAAA, false);
        if (attributionDataInvalid) graphics.drawString(font,
                Component.translatable("screen.wapiticraft_musicians.skin_credits.invalid"), left + 14, top + 48, 0xFFFF7070, false);
        int end = Math.min(credits.size(), scroll + visibleRows());
        for (int index = scroll; index < end; index++) {
            Credit credit = credits.get(index);
            int y = listTop() + (index - scroll) * ROW_HEIGHT;
            boolean hover = mouseX >= left + 12 && mouseX <= left + PANEL_WIDTH - 12
                    && mouseY >= y - 2 && mouseY < y + ROW_HEIGHT - 2;
            Component name = credit.playerSource()
                    ? Component.translatable("screen.wapiticraft_musicians.skin_credits.player_source", credit.author())
                    : credit.primary()
                        ? Component.translatable("screen.wapiticraft_musicians.skin_credits.primary", credit.author(), credit.license())
                        : Component.translatable("screen.wapiticraft_musicians.skin_credits.inherited", credit.author(), credit.license());
            graphics.drawString(font, name, left + 14, y, 0xFFE1DCCF, false);
            Component source = Component.translatable("screen.wapiticraft_musicians.skin_credits.open_source");
            graphics.drawString(font, source.copy().withStyle(style -> style.withUnderlined(hover)), left + PANEL_WIDTH - 94, y,
                    hover ? 0xFFFFD36A : 0xFFC8B58F, false);
            if (hover) graphics.renderTooltip(font, Component.literal(credit.sourceUrl()), mouseX, mouseY);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int left = width / 2 - PANEL_WIDTH / 2;
            int end = Math.min(credits.size(), scroll + visibleRows());
            for (int index = scroll; index < end; index++) {
                int y = listTop() + (index - scroll) * ROW_HEIGHT;
                if (mouseY >= y - 2 && mouseY < y + ROW_HEIGHT - 2
                        && mouseX >= left + PANEL_WIDTH - 100 && mouseX <= left + PANEL_WIDTH - 10) {
                    Credit credit = credits.get(index);
                    if (isHttps(credit.sourceUrl())) ConfirmLinkScreen.confirmLinkNow(this, credit.sourceUrl(), true);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int top = listTop();
        if (mouseX >= width / 2 - PANEL_WIDTH / 2 && mouseX <= width / 2 + PANEL_WIDTH / 2
                && mouseY >= top && mouseY <= panelTop() + 204) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(scrollY)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private record ParsedCredits(List<Credit> credits, boolean invalid) {}
    private record Credit(String author, String license, String sourceUrl, boolean primary, boolean playerSource) {}
}
