package fr.wapiticraft.musicians.client;

import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import fr.wapiticraft.musicians.BedAssignmentNetwork;

/** A small, fully interactive client view; every mutation is revalidated on the server. */
public final class BedAssignmentScreen extends Screen {
    private final BedAssignmentNetwork.Snapshot snapshot;
    private UUID selected;
    private int page;
    private static final int ROWS = 5;
    private BedAssignmentScreen(BedAssignmentNetwork.Snapshot snapshot) {
        super(Component.translatable("screen.wapiticraft_musicians.bed.title"));
        this.snapshot = snapshot;
        this.selected = snapshot.occupant();
    }
    public static void open(BedAssignmentNetwork.Snapshot snapshot) {
        Minecraft.getInstance().setScreen(new BedAssignmentScreen(snapshot));
    }
    @Override protected void init() {
        int left = width / 2 - 120, top = height / 2 - 70;
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.bed.previous"), b -> { page = Math.max(0, page - 1); rebuildWidgets(); })
                .bounds(left, top + 125, 75, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.bed.next"), b -> { page = Math.min(maxPage(), page + 1); rebuildWidgets(); })
                .bounds(left + 165, top + 125, 75, 20).build());
        int start = page * ROWS;
        for (int i = start; i < Math.min(snapshot.candidates().size(), start + ROWS); i++) {
            BedAssignmentNetwork.Candidate candidate = snapshot.candidates().get(i);
            Component label = Component.literal((candidate.id().equals(selected) ? "✓ " : "") + candidate.name());
            addRenderableWidget(Button.builder(label, b -> { selected = candidate.id(); rebuildWidgets(); })
                    .bounds(left, top + 30 + (i - start) * 19, 240, 18).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.bed.assign"), b -> send(BedAssignmentNetwork.Action.ASSIGN, selected))
                .bounds(left, top + 150, 115, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.bed.clear"), b -> send(BedAssignmentNetwork.Action.CLEAR, null))
                .bounds(left + 125, top + 150, 115, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(left + 70, top + 176, 100, 20).build());
    }
    private int maxPage() { return Math.max(0, (snapshot.candidates().size() - 1) / ROWS); }
    private void send(BedAssignmentNetwork.Action action, UUID musician) {
        PacketDistributor.sendToServer(new BedAssignmentNetwork.Request(action, snapshot.bed(), musician));
    }
    @Override public void onClose() {
        PacketDistributor.sendToServer(new BedAssignmentNetwork.Request(BedAssignmentNetwork.Action.CLOSE, snapshot.bed(), null));
        super.onClose();
    }
    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        int left = width / 2 - 132, top = height / 2 - 85;
        graphics.fill(left, top, left + 264, top + 224, 0xFF202024);
        graphics.renderOutline(left, top, 264, 224, 0xFF8B8B8B);
        graphics.drawCenteredString(font, title, width / 2, top + 8, 0xFFFFFF);
        Component occupant = snapshot.occupiedOther()
                ? (snapshot.occupantName().isBlank()
                    ? Component.translatable("screen.wapiticraft_musicians.bed.occupied_other")
                    : Component.translatable("screen.wapiticraft_musicians.bed.occupied_other_named", snapshot.occupantName()))
                : snapshot.occupant() == null
                    ? Component.translatable("screen.wapiticraft_musicians.bed.unoccupied")
                    : snapshot.occupantName().isBlank()
                        ? Component.translatable("screen.wapiticraft_musicians.bed.occupied_unknown")
                        : Component.translatable("screen.wapiticraft_musicians.bed.occupied", snapshot.occupantName());
        graphics.drawCenteredString(font, occupant, width / 2, top + 21, 0xD8D8D8);
        Component heading = snapshot.status().isEmpty()
                ? Component.translatable("screen.wapiticraft_musicians.bed.available")
                : Component.translatable(snapshot.status());
        graphics.drawCenteredString(font, heading, width / 2, top + 30,
                snapshot.status().isEmpty() ? 0xAAAAAA : 0xFFE080);
        super.render(graphics, mouseX, mouseY, partialTick);
        if (snapshot.candidates().isEmpty()) graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_musicians.bed.none"), width / 2, top + 65, 0xAAAAAA);
    }
    private static final class CommonComponents {
        private static final Component GUI_DONE = Component.translatable("gui.done");
    }
}
