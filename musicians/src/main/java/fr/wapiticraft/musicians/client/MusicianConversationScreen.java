package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.MusicianConversation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import java.net.URI;

/** Choice-based, localized conversation with a musician. */
public final class MusicianConversationScreen extends Screen {
    private MusicianConversation.View view;
    private boolean confirmingRecruitment;
    private int stagePage;
    private String confirmationLineKey = "";
    private static final int PANEL_W = 310;
    private static final int PANEL_H = 265;

    private MusicianConversationScreen(MusicianConversation.View view) {
        super(Component.translatable("screen.wapiticraft_musicians.conversation.title"));
        this.view = view;
    }

    public static void open(MusicianConversation.View view) {
        Minecraft.getInstance().setScreen(new MusicianConversationScreen(view));
    }

    @Override protected void init() {
        int left = (width - PANEL_W) / 2;
        int top = (height - PANEL_H) / 2;
        clearWidgets();
        if (!view.stageOptions().isEmpty()) {
            int pageSize = 3;
            int first = stagePage * pageSize;
            int end = Math.min(first + pageSize, view.stageOptions().size());
            for (int i = first; i < end; i++) {
                var option = view.stageOptions().get(i);
                addRenderableWidget(Button.builder(option.label(), b ->
                        choose("place_" + Long.toUnsignedString(option.position().asLong(), 36)))
                        .bounds(left + 19, top + 164 + (i - first) * 22, 272, 20).build());
            }
            var previous = addRenderableWidget(Button.builder(Component.literal("‹"), b -> {
                stagePage--;
                rebuildWidgets();
            }).bounds(left + 19, top + 234, 34, 20).build());
            previous.active = stagePage > 0;
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.conversation.back"),
                    b -> choose("back")).bounds(left + 58, top + 234, 194, 20).build());
            var next = addRenderableWidget(Button.builder(Component.literal("›"), b -> {
                stagePage++;
                rebuildWidgets();
            }).bounds(left + 257, top + 234, 34, 20).build());
            next.active = end < view.stageOptions().size();
            return;
        }
        if (confirmingRecruitment) {
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.conversation.confirm"), b -> choose("recruit"))
                .bounds(left + 22, top + 170, 128, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.conversation.back"), b -> { confirmingRecruitment = false; rebuildWidgets(); })
                .bounds(left + 160, top + 170, 128, 20).build());
            return;
        }
        String[][] choices = view.recruited()
            ? new String[][]{{"about", "ask_about"}, {"guitar", "ask_guitar"}, {"singing", "ask_singing"}, {"piano", "ask_piano"}, {"drums", "ask_drums"}, {"leave", "close"}}
            : new String[][]{{"about", "ask_about"}, {"guitar", "ask_guitar"}, {"singing", "ask_singing"}, {"piano", "ask_piano"}, {"drums", "ask_drums"}, {"invite", "invite"}, {"leave", "close"}};
        if (view.contractHeld() && view.recruited()) {
            choices = new String[][]{{"about", "ask_about"}, {"guitar", "ask_guitar"}, {"singing", "ask_singing"},
                {"piano", "ask_piano"}, {"drums", "ask_drums"}, {"assign_show", "assign_show"}, {"leave", "close"}};
        }
        int cols = 2;
        int buttonW = 132;
        int gap = 8;
        int startX = left + 19;
        int startY = top + 164;
        for (int i = 0; i < choices.length; i++) {
            final String action = choices[i][0];
            int x = startX + (i % cols) * (buttonW + gap);
            int y = startY + (i / cols) * 22;
            if (y + 20 > top + PANEL_H - 5) break;
            addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.conversation." + choices[i][1]), b -> {
                if ("invite".equals(action)) {
                    confirmingRecruitment = true;
                    confirmationLineKey = "dialogue.wapiticraft_musicians.profile." + view.dialogueSet() + ".invite";
                    rebuildWidgets();
                }
                else choose(action);
            }).bounds(x, y, buttonW, 20).build());
        }
    }

    private void choose(String action) {
        PacketDistributor.sendToServer(new MusicianConversation.Choice(view.musician(), action));
        if ("leave".equals(action)) onClose();
        else if ("recruit".equals(action)) confirmingRecruitment = false;
    }

    @Override public void onClose() {
        PacketDistributor.sendToServer(new MusicianConversation.Choice(view.musician(), "leave"));
        super.onClose();
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        int left = (width - PANEL_W) / 2;
        int top = (height - PANEL_H) / 2;
        graphics.fill(left, top, left + PANEL_W, top + PANEL_H, 0xF0202020);
        graphics.fill(left + 1, top + 1, left + PANEL_W - 1, top + PANEL_H - 1, 0xF02F2A23);
        graphics.fill(left, top, left + PANEL_W, top + 2, 0xFF8A6842);
        ResourceLocation skin = skinTexture();
        graphics.blit(skin, left + 18, top + 17, 32, 32, 8, 8, 8, 8, 64, 64);
        graphics.blit(skin, left + 18, top + 17, 32, 32, 40, 8, 8, 8, 64, 64);
        graphics.drawString(font, Component.literal(view.name()), left + 59, top + 18, 0xFFF5D58A, false);
        graphics.drawString(font, Component.translatable(view.recruited()
            ? "screen.wapiticraft_musicians.conversation.recruited" : "screen.wapiticraft_musicians.conversation.visitor"),
            left + 59, top + 31, 0xFFB8B8B8, false);
        drawWrapped(graphics, Component.translatable(view.biographyKey()), left + 59, top + 44, 232, 0xFFE1DCCF, 2);
        if (hasSkinCredit()) {
            Component credit = view.skinProvider().equals("skinrender")
                ? Component.translatable("screen.wapiticraft_musicians.conversation.skin_player_credit",
                    view.skinCreditName(), Component.translatable("screen.wapiticraft_musicians.conversation.skin_player_source"))
                : Component.translatable("screen.wapiticraft_musicians.conversation.skin_credit",
                    view.skinName(), view.skinCreditName(), view.skinLicense(), Component.translatable("screen.wapiticraft_musicians.conversation.skin_source_name"));
            boolean hoveringCredit = hasSkinPage() && isOverSkinCredit(mouseX, mouseY, left, top);
            drawWrapped(graphics, credit.copy().withStyle(style -> style.withUnderlined(hoveringCredit)),
                left + 20, top + 63, 270, hoveringCredit ? 0xFFFFD36A : 0xFFC8B58F, 2);
            if (hoveringCredit) graphics.renderTooltip(font,
                Component.translatable("screen.wapiticraft_musicians.conversation.skin_source_tooltip"), mouseX, mouseY);
        }
        if (confirmingRecruitment) {
            drawWrapped(graphics, Component.translatable(confirmationLineKey), left + 20, top + 89, 270, 0xFFFFFFFF, 3);
            drawWrapped(graphics, Component.translatable("screen.wapiticraft_musicians.conversation.confirm_prompt", view.name()),
                left + 20, top + 125, 270, 0xFFFFE3A3, 2);
        } else {
            drawWrapped(graphics, Component.translatable(view.responseKey()), left + 20, top + 87, 270, 0xFFFFFFFF, 4);
            drawFood(graphics, left + 20, top + 129);
            drawSkills(graphics, left + 20, top + 142);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int left = (width - PANEL_W) / 2;
        int top = (height - PANEL_H) / 2;
        if (button == 0 && hasSkinCredit() && hasSkinPage() && isOverSkinCredit(mouseX, mouseY, left, top)) {
            SkinCreditsScreen.open(this, view);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean hasSkinCredit() {
        return view.skinProvider().equals("skinrender")
            ? view.skinCreditName() != null && !view.skinCreditName().isBlank()
            : view.skinLicense() != null && !view.skinLicense().isBlank();
    }

    private ResourceLocation skinTexture() {
        ResourceLocation localFallback = ResourceLocation.fromNamespaceAndPath(
            "wapiticraft_musicians", "textures/entity/musician/cyan_hoodie.png");
        if (fr.wapiticraft.musicians.SkinIdentity.isPublicationId(view.skin())
                && (view.skinProvider().equals("skinrender") || (view.skinLicense() != null && !view.skinLicense().isBlank()))) {
            return CommunitySkinTextureCache.textureOrFallback(view.skin(), view.skinName(), view.skinLicense(),
                view.skinCreditName(), view.skinPage(), view.skinPage(), localFallback);
        }
        return ResourceLocation.fromNamespaceAndPath("wapiticraft_musicians",
            "textures/entity/musician/" + safeSkin(view.skin()) + ".png");
    }

    private boolean hasSkinPage() {
        if (view.skinPage() == null || view.skinPage().isBlank()) return false;
        try {
            URI uri = URI.create(view.skinPage());
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private boolean isOverSkinCredit(double mouseX, double mouseY, int left, int top) {
        return mouseX >= left + 20 && mouseX <= left + PANEL_W - 20
            && mouseY >= top + 61 && mouseY <= top + 82;
    }

    private void drawSkills(GuiGraphics graphics, int x, int y) {
        int[] skills = {view.guitar(), view.singing(), view.piano(), view.drums()};
        String[] names = {"guitar", "singing", "piano", "drums"};
        for (int i = 0; i < skills.length; i++) {
            int colX = x + (i % 2) * 137;
            int rowY = y + (i / 2) * 10;
            graphics.drawString(font, Component.translatable("skill.wapiticraft_musicians." + names[i]), colX, rowY, 0xFFBEB7A9, false);
            int amount = Math.max(0, Math.min(100, skills[i]));
            graphics.fill(colX + 48, rowY + 2, colX + 112, rowY + 8, 0xFF48423A);
            graphics.fill(colX + 48, rowY + 2, colX + 48 + (64 * amount / 100), rowY + 8, 0xFFB0874F);
        }
    }

    private void drawFood(GuiGraphics graphics, int x, int y) {
        int food = Math.max(0, Math.min(20, view.food()));
        graphics.drawString(font, Component.translatable("screen.wapiticraft_musicians.conversation.food", food),
            x, y, food <= 4 ? 0xFFFF8C76 : 0xFFE1DCCF, false);
        int barX = x + 93;
        int barWidth = 104;
        graphics.fill(barX, y + 2, barX + barWidth, y + 8, 0xFF48423A);
        graphics.fill(barX, y + 2, barX + (barWidth * food / 20), y + 8,
            food <= 4 ? 0xFFC94C44 : food <= 9 ? 0xFFD69A42 : 0xFF8DAE63);
    }

    private void drawWrapped(GuiGraphics graphics, Component component, int x, int y, int lineWidth, int color, int maxLines) {
        var lines = font.split(component, lineWidth);
        for (int i = 0; i < Math.min(lines.size(), maxLines); i++) graphics.drawString(font, lines.get(i), x, y + i * 10, color, false);
    }

    private static String safeSkin(String skin) { return skin != null && skin.matches("[a-z0-9_]{1,64}") ? skin : "steve"; }
}
