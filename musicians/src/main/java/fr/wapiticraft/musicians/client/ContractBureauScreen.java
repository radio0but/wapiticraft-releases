package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.ContractBureauNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import fr.wapiticraft.musicians.ContractBureauMenu;
import fr.wapiticraft.musicians.ContractBureauBlockEntity;
import fr.wapiticraft.musicians.ContractIdentity;
import fr.wapiticraft.musicians.MusicianRegistry;
import fr.wapiticraft.musicians.Musicians;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Compact, unblurred programming screen; all state changes are confirmed by the server. */
@EventBusSubscriber(modid = Musicians.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ContractBureauScreen extends AbstractContainerScreen<ContractBureauMenu> {
    private ContractBureauNetwork.Snapshot snapshot;
    private int day;
    private int hour;
    private int minute;
    private int refreshTicks;
    private boolean localSelectionDirty;
    private boolean pendingSchedule;
    private int archivePage;
    private final Button[] archiveRows = new Button[3];
    private Button archiveBack;
    private Button archiveNext;
    private Button authorButton;
    private Button scheduleButton;
    private Button copyButton;
    private boolean realMode;
    private final java.util.List<Button> minecraftAdjustments = new java.util.ArrayList<>();
    private net.minecraft.client.gui.components.EditBox realDate;
    private net.minecraft.client.gui.components.EditBox realZone;
    private Button cancelButton;
    private java.util.UUID pendingCancellation;

    public ContractBureauScreen(ContractBureauMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 316;
        imageHeight = 232;
    }

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(MusicianRegistry.BUREAU_MENU.get(), ContractBureauScreen::new);
    }

    public static void open(ContractBureauNetwork.Snapshot snapshot) {
        if (Minecraft.getInstance().screen instanceof ContractBureauScreen current
                && current.menu.containerId == snapshot.menuId()) current.applySnapshot(snapshot);
    }

    public static void showBands(fr.wapiticraft.musicians.BandBookingMenu.View view){
        var current=Minecraft.getInstance().screen;
        if(current instanceof ContractBureauScreen bureau&&bureau.menu.containerId==view.menu())
            Minecraft.getInstance().setScreen(bureau.new BandSelection(view));
    }

    private final class BandSelection extends net.minecraft.client.gui.screens.Screen {
        private static final String KEY="screen.wapiticraft_musicians.contract_bureau.";
        private final fr.wapiticraft.musicians.BandBookingMenu.View state;
        private int first;
        BandSelection(fr.wapiticraft.musicians.BandBookingMenu.View state){
            super(Component.translatable(KEY+(state.band()==null?"choose_band":"choose_setlist")));
            this.state=state;
        }
        @Override protected void init(){
            int x=width/2-104,y=height/2-66;
            for(int row=0;row<5&&row+first<state.rows().size();row++){
                var entry=state.rows().get(row+first);
                addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(entry.name(),198)),b->{
                    onClose();
                    boolean groups=state.band()==null;
                    PacketDistributor.sendToServer(new ContractBureauNetwork.Request(groups?
                        ContractBureauNetwork.Action.LIST_BAND_SETLISTS:ContractBureauNetwork.Action.BIND_BAND,
                        state.pos(),state.menu(),0,0,0,0,state.contract(),
                        (groups?entry.id():state.band()).toString(),groups?"":entry.id().toString()));
                }).bounds(x,y+row*22,208,20).build());
            }
            addRenderableWidget(Button.builder(Component.literal("<"),b->{first=Math.max(0,first-5);rebuildWidgets();})
                .bounds(x,y+115,30,20).build()).active=first>0;
            addRenderableWidget(Button.builder(Component.literal(">"),b->{first+=5;rebuildWidgets();})
                .bounds(x+178,y+115,30,20).build()).active=first+5<state.rows().size();
            addRenderableWidget(Button.builder(Component.translatable("gui.back"),b->onClose())
                .bounds(x+36,y+115,136,20).build());
        }
        @Override public void render(GuiGraphics g,int mx,int my,float partial){
            super.render(g,mx,my,partial);
            g.drawCenteredString(font,title,width/2,height/2-84,0xffffff);
            if(state.rows().isEmpty())g.drawCenteredString(font,Component.translatable(KEY+
                (state.band()==null?"no_bands":"no_setlists")),width/2,height/2-28,0xffffff);
        }
        @Override public void onClose(){Minecraft.getInstance().setScreen(ContractBureauScreen.this);}
        @Override public boolean isPauseScreen(){return false;}
    }

    private Button button(String key, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(Component.translatable(
                "screen.wapiticraft_musicians.contract_bureau." + key), b -> action.run())
                .bounds(leftPos + x, topPos + y, w, 17).build());
    }

    @Override
    protected void init() {
        super.init();
        minecraftAdjustments.clear();
        minecraftAdjustments.add(button("adjust_down", 8, 47, 21, () -> changeDay(-1)));
        minecraftAdjustments.add(button("adjust_up", 75, 47, 21, () -> changeDay(1)));
        minecraftAdjustments.add(button("adjust_down", 112, 47, 21, () -> changeHour(-1)));
        minecraftAdjustments.add(button("adjust_up", 179, 47, 21, () -> changeHour(1)));
        minecraftAdjustments.add(button("minute_down", 216, 47, 29, () -> changeMinute(-10)));
        minecraftAdjustments.add(button("minute_up", 279, 47, 29, () -> changeMinute(10)));
        String previousDate = realDate == null ? "" : realDate.getValue();
        String previousZone = realZone == null ? "" : realZone.getValue();
        realDate = addRenderableWidget(new net.minecraft.client.gui.components.EditBox(font,
                leftPos + 8, topPos + 47, 138, 17, Component.literal("YYYY-MM-DD HH:mm")));
        realDate.setMaxLength(40);
        realDate.setHint(Component.literal("YYYY-MM-DD HH:mm"));
        realZone = addRenderableWidget(new net.minecraft.client.gui.components.EditBox(font,
                leftPos + 151, topPos + 47, 157, 17, Component.literal("America/Toronto")));
        realZone.setMaxLength(80);
        realZone.setHint(Component.literal("America/Toronto"));
        realDate.setValue(previousDate);
        realZone.setValue(previousZone);
        updateClockMode();
        authorButton = button("create_original", 29, 70, 80, () -> send(ContractBureauNetwork.Action.CREATE_ORIGINAL));
        scheduleButton = button("schedule", 111, 70, 98, this::program);
        copyButton = button("copy", 211, 70, 97, () -> send(ContractBureauNetwork.Action.COPY_TWO));
        cancelButton = button("cancel_show", 243, 151, 65, this::cancelShow);
        button("purge_archive", 243, 169, 65, () -> send(ContractBureauNetwork.Action.PURGE));
        button("link_stage", 243, 188, 65, () -> send(ContractBureauNetwork.Action.LIST_STAGES));
        button("playback_options_short", 243, 206, 65, () -> new PlaybackOptions().show());
        for (int row = 0; row < archiveRows.length; row++) {
            final int index = row;
            archiveRows[row] = button("archive_entry", 6, 149 + row * 18, 67, () -> {
                if (snapshot == null) return;
                PacketDistributor.sendToServer(new ContractBureauNetwork.Request(
                        ContractBureauNetwork.Action.READ_ORIGINAL, snapshot.pos(), menu.containerId,
                        archivePage * archiveRows.length + index, 0, 0, snapshot.archiveRevision(), null));
            });
        }
        archiveBack = button("adjust_down", 6, 206, 30, () -> {
            archivePage--;
            updateActionButtons();
        });
        archiveNext = button("adjust_up", 43, 206, 30, () -> {
            archivePage++;
            updateActionButtons();
        });
        updateActionButtons();
    }

    private void updateClockMode() {
        for (Button button : minecraftAdjustments) button.visible = !realMode;
        realDate.setVisible(realMode);
        realZone.setVisible(realMode);
        if (!realMode) {
            realDate.setFocused(false);
            realZone.setFocused(false);
        }
    }

    private final class PlaybackOptions extends net.minecraft.client.gui.screens.Screen {
        private static final String KEY = "screen.wapiticraft_musicians.contract_bureau.";

        PlaybackOptions() { super(Component.translatable(KEY + "playback_options")); }

        void show() { Minecraft.getInstance().setScreen(this); }

        private void option(String key, int x, int y, int width, Runnable action) {
            addRenderableWidget(Button.builder(Component.translatable(KEY + key), button -> action.run())
                    .bounds(x, y, width, 20).build());
        }

        @Override protected void init() {
            int x = (width - 286) / 2, y = (height - 170) / 2;
            option(realMode ? "clock_real" : "clock_minecraft", x, y + 18, 140, () -> {
                realMode = !realMode;
                onClose();
            });
            option(snapshot != null && snapshot.warpTime() ? "warp_on" : "warp_off", x + 146, y + 18, 140,
                    () -> { onClose(); send(ContractBureauNetwork.Action.TOGGLE_WARP); });
            option("media_list", x, y + 42, 286, () -> ShowMediaScreen.open(ContractBureauScreen.this));
            option("live_mode", x, y + 66, 140, () -> {
                onClose();
                if (snapshot != null) send(snapshot.showStatusKey().endsWith(".started")
                        ? ContractBureauNetwork.Action.START_LIVE : ContractBureauNetwork.Action.LIVE_MODE);
            });
            option("finish_live", x + 146, y + 66, 140,
                    () -> { onClose(); send(ContractBureauNetwork.Action.FINISH_LIVE); });
            var duration = addRenderableWidget(new net.minecraft.client.gui.components.EditBox(font,
                    x, y + 90, 140, 20, Component.translatable(KEY + "live_duration")));
            duration.setHint(Component.translatable(KEY + "live_duration"));
            duration.setMaxLength(4);
            duration.setFilter(text -> text.matches("[0-9]*"));
            option("save_duration", x + 146, y + 90, 140, () -> {
                if (snapshot == null || duration.getValue().isEmpty()) return;
                int minutes = Integer.parseInt(duration.getValue());
                onClose();
                PacketDistributor.sendToServer(new ContractBureauNetwork.Request(
                        ContractBureauNetwork.Action.SET_LIVE_MINUTES, snapshot.pos(), menu.containerId, minutes, 0, 0));
            });
            option("choose_band",x,y+114,286,()->{onClose();send(ContractBureauNetwork.Action.LIST_BANDS);});
            addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                    .bounds(x + 73, y + 140, 140, 20).build());
        }

        @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, (height - 170) / 2 + 4, 0xFFFFFF);
        }

        @Override public void onClose() { Minecraft.getInstance().setScreen(ContractBureauScreen.this); }
        @Override public boolean isPauseScreen() { return false; }
    }

    private void program() {
        if (!realMode) {
            send(ContractBureauNetwork.Action.PROGRAM);
        } else if (snapshot != null) {
            PacketDistributor.sendToServer(new ContractBureauNetwork.Request(ContractBureauNetwork.Action.PROGRAM_REAL,
                    snapshot.pos(), menu.containerId, 0, 0, 0, 0, null, realDate.getValue(), realZone.getValue()));
        }
    }

    private void cancelShow() {
        var contract = fr.wapiticraft.musicians.ContractIdentity.canonicalId(menu.getSlot(0).getItem()).orElse(null);
        if (snapshot == null || contract == null) return;
        if (contract.equals(pendingCancellation)) {
            PacketDistributor.sendToServer(new ContractBureauNetwork.Request(ContractBureauNetwork.Action.CANCEL,
                    snapshot.pos(), menu.containerId, 0, 0, 0, 0, contract));
            pendingCancellation = null;
        } else {
            pendingCancellation = contract;
        }
        updateActionButtons();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (x >= leftPos + 6 && x < leftPos + 73 && y >= topPos + 137 && y < topPos + 224 && vertical != 0) {
            archivePage += vertical > 0 ? -1 : 1;
            updateActionButtons();
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    private void changeDay(int amount) {
        if (snapshot == null) return;
        localSelectionDirty = true;
        day = Math.max(0, Math.min(day + amount, Math.toIntExact(Math.min(Integer.MAX_VALUE, snapshot.currentDay() + 36_500L))));
    }

    private void changeHour(int amount) {
        if (snapshot == null) return;
        localSelectionDirty = true;
        int total = hour + amount;
        if (total < 0) { hour = 23; changeDay(-1); }
        else if (total >= 24) { hour = 0; changeDay(1); }
        else hour = total;
    }

    private void changeMinute(int amount) {
        if (snapshot == null) return;
        localSelectionDirty = true;
        int total = minute + amount;
        while (total < 0) { total += 60; changeHour(-1); }
        while (total >= 60) { total -= 60; changeHour(1); }
        minute = total;
    }

    void chooseMedia(String filename) {
        if (snapshot != null) PacketDistributor.sendToServer(new ContractBureauNetwork.Request(
                ContractBureauNetwork.Action.SET_MIDI, snapshot.pos(), menu.containerId,
                0, 0, 0, 0, null, "", filename));
    }

    void linkNamedStage(net.minecraft.core.BlockPos stage) {
        if (snapshot != null) PacketDistributor.sendToServer(new ContractBureauNetwork.Request(
                ContractBureauNetwork.Action.LINK_NAMED_STAGE, snapshot.pos(), menu.containerId,
                0, 0, 0, 0, null, "", Long.toString(stage.asLong())));
    }

    private void send(ContractBureauNetwork.Action action) {
        if (snapshot == null) return;
        if (action == ContractBureauNetwork.Action.PROGRAM) pendingSchedule = true;
        PacketDistributor.sendToServer(new ContractBureauNetwork.Request(action, snapshot.pos(), menu.containerId, day, hour, minute));
    }

    private void applySnapshot(ContractBureauNetwork.Snapshot updated) {
        if (snapshot == null && !updated.realDisplay().isEmpty() && realDate != null) {
            String text = updated.realDisplay();
            int zoneStart = text.lastIndexOf('[');
            if (zoneStart > 16 && text.endsWith("]")) {
                realMode = true;
                realDate.setValue(text.substring(0, 16));
                realZone.setValue(text.substring(zoneStart + 1, text.length() - 1));
                updateClockMode();
            }
        }
        snapshot = updated;
        boolean actionResponse = !updated.messageKey().isEmpty();
        if (actionResponse && pendingSchedule) {
            pendingSchedule = false;
            localSelectionDirty = false;
        }
        if (!localSelectionDirty && !pendingSchedule) {
            day = updated.targetDay();
            hour = updated.targetHour();
            minute = updated.targetMinute();
        }
        updateActionButtons();
    }

    private void updateActionButtons() {
        int count = snapshot == null ? 0 : snapshot.archiveSize();
        archivePage = Math.max(0, Math.min(archivePage, (count - 1) / archiveRows.length));
        for (int row = 0; row < archiveRows.length; row++) {
            Button entry = archiveRows[row];
            if (entry == null) continue;
            int index = archivePage * archiveRows.length + row;
            entry.visible = index < count;
            entry.setMessage(Component.translatable(
                    "screen.wapiticraft_musicians.contract_bureau.archive_entry", index + 1));
        }
        if (archiveBack != null) archiveBack.active = archivePage > 0;
        if (archiveNext != null) archiveNext.active = (archivePage + 1) * archiveRows.length < count;
        if (authorButton == null) return;
        var document = menu.getSlot(0).getItem();
        boolean original = ContractBureauBlockEntity.isOriginal(document);
        authorButton.active = snapshot != null && ContractBureauBlockEntity.canAuthor(document);
        boolean canCancel = snapshot != null && original && snapshot.hasShow()
                && !snapshot.showStatusKey().endsWith(".cancelled");
        copyButton.active = canCancel;
        cancelButton.active = canCancel;
        if (!canCancel || !fr.wapiticraft.musicians.ContractIdentity.canonicalId(document)
                .filter(id -> id.equals(pendingCancellation)).isPresent()) pendingCancellation = null;
        cancelButton.setMessage(Component.translatable("screen.wapiticraft_musicians.contract_bureau."
                + (pendingCancellation == null ? "cancel_show" : "confirm_cancel")));
        scheduleButton.active = snapshot != null && original && snapshot.hasOriginal();
        scheduleButton.setMessage(Component.translatable(snapshot != null && snapshot.hasShow()
                ? "screen.wapiticraft_musicians.contract_bureau.reschedule"
                : "screen.wapiticraft_musicians.contract_bureau.schedule"));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateActionButtons();
        if (++refreshTicks >= 20) {
            refreshTicks = 0;
            send(ContractBureauNetwork.Action.REFRESH);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF202024);
        graphics.renderOutline(leftPos, topPos, imageWidth, imageHeight, 0xFF8B8B8B);
        for (var slot : menu.slots) {
            int x = leftPos + slot.x - 1;
            int y = topPos + slot.y - 1;
            graphics.fill(x, y, x + 18, y + 18, 0xFF48484C);
            graphics.renderOutline(x, y, 18, 18, slot == menu.getSlot(0) ? 0xFFE2BF76 : 0xFF808086);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, Component.translatable(
                "screen.wapiticraft_musicians.contract_bureau.archive"), 6, 137, 0xFFFFFF, false);
        graphics.drawCenteredString(font, title, imageWidth / 2, 4, 0xFFFFFF);
        graphics.drawString(font, playerInventoryTitle, 78, 140, 0xDDDDDD);
        if (snapshot == null) return;
        String key = "screen.wapiticraft_musicians.contract_bureau.";
        graphics.drawCenteredString(font, Component.translatable(key + "world_time", Long.toString(snapshot.currentDay()),
                twoDigits(snapshot.currentHour()), twoDigits(snapshot.currentMinute())), imageWidth / 2, 15, 0xD8D8D8);
        if (realMode || !snapshot.realDisplay().isEmpty()) {
            graphics.drawCenteredString(font, snapshot.realDisplay(), imageWidth / 2, 26, 0xFFE080);
        }
        if (!realMode) {
        if (snapshot.realDisplay().isEmpty()) graphics.drawCenteredString(font, Component.translatable(key + "target_time", Integer.toString(day),
                twoDigits(hour), twoDigits(minute)), imageWidth / 2, 26, 0xFFE080);
        graphics.drawCenteredString(font, Component.translatable(key + "day"), 52, 37, 0xEEEEEE);
        graphics.drawCenteredString(font, Component.translatable(key + "hour"), 156, 37, 0xEEEEEE);
        graphics.drawCenteredString(font, Component.translatable(key + "minute"), 262, 37, 0xEEEEEE);
        graphics.drawCenteredString(font, Integer.toString(day), 52, 52, 0xFFFFFF);
        graphics.drawCenteredString(font, twoDigits(hour), 156, 52, 0xFFFFFF);
        graphics.drawCenteredString(font, twoDigits(minute), 262, 52, 0xFFFFFF);
        }
        Component state = Component.translatable(snapshot.showStatusKey(), Component.translatable(snapshot.reasonKey()));
        graphics.drawCenteredString(font, state, imageWidth / 2, 91, 0xFFE080);
        Component estimate = snapshot.reliable() && snapshot.hasShow() ? etaText(snapshot.etaSeconds())
                : Component.translatable(key + "estimate_unavailable");
        graphics.drawCenteredString(font, estimate, imageWidth / 2, 102, 0xC8C8C8);
        int delay = Math.max(0, day - (int) Math.min(Integer.MAX_VALUE, snapshot.currentDay()));
        if (snapshot.plannedEnd().getString().isEmpty()) {
            if (snapshot.realDisplay().isEmpty()) graphics.drawCenteredString(font, Component.translatable(key + "delay", Integer.toString(delay)),
                    imageWidth / 2, 113, 0xC8C8C8);
        } else {
            graphics.drawCenteredString(font, snapshot.plannedEnd(), imageWidth / 2, 113, 0xFFE080);
        }
        var document = menu.getSlot(0).getItem();
        String hint = ContractIdentity.isCopy(document) ? "copy_read_only"
                : ContractBureauBlockEntity.isOriginal(document) ? "retrieve_original" : "no_original";
        Component notice = Component.translatable(snapshot.messageKey().isEmpty() ? key + hint : snapshot.messageKey());
        graphics.drawCenteredString(font, notice, imageWidth / 2, 125, 0xA0D0A0);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        if (hoveredSlot == menu.getSlot(0) && !hoveredSlot.hasItem() && menu.getCarried().isEmpty()) {
            graphics.renderTooltip(font, Component.translatable("screen.wapiticraft_musicians.contract_bureau.document_slot"), mouseX, mouseY);
        }
    }

    private static Component etaText(long seconds) {
        long safeSeconds = Math.max(0L, seconds);
        long hours = safeSeconds / 3_600L;
        long minutes = safeSeconds / 60L % 60L;
        long remainingSeconds = safeSeconds % 60L;
        return hours > 0L
                ? Component.translatable("screen.wapiticraft_musicians.contract_bureau.estimate_hours",
                    Long.toString(hours), twoDigits((int) minutes), twoDigits((int) remainingSeconds))
                : Component.translatable("screen.wapiticraft_musicians.contract_bureau.estimate",
                    twoDigits((int) (safeSeconds / 60L)), twoDigits((int) remainingSeconds));
    }

    private static String twoDigits(int value) {
        return String.format(java.util.Locale.ROOT, "%02d", value);
    }
}
