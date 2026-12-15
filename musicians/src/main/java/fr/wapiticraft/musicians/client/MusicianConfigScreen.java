package fr.wapiticraft.musicians.client;

import java.util.List;
import java.util.function.Consumer;
import fr.wapiticraft.musicians.MusicianDifficulty;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Client view for server-owned Musicians settings. Networking is injected by the payload handler. */
public final class MusicianConfigScreen extends Screen {
    private static final int PAGE_SIZE = 4;
    private final Screen parent;
    private final Consumer<Request> requestSender;
    private Snapshot snapshot;
    private EditBox usernameInput;
    private int page;
    private boolean waitingForServer;
    private String localStatusKey = "";
    private Tab tab = Tab.NEEDS;
    private Button addButton;
    private Button previousButton;
    private Button nextButton;
    private Button skinTabButton;
    private Button needsTabButton;
    private final java.util.List<Button> difficultyButtons = new java.util.ArrayList<>();
    private final java.util.List<Button> removeButtons = new java.util.ArrayList<>();

    private MusicianConfigScreen(Screen parent, Snapshot snapshot, Consumer<Request> requestSender) {
        super(Component.translatable("screen.wapiticraft_musicians.config.title"));
        this.parent = parent;
        this.snapshot = snapshot;
        this.requestSender = requestSender;
    }

    /** Opens the view after the server has sent the authoritative settings snapshot. */
    public static void open(Screen parent, Snapshot snapshot, Consumer<Request> requestSender) {
        Minecraft.getInstance().setScreen(new MusicianConfigScreen(parent, snapshot, requestSender));
    }

    /** Applies a server reply to the currently open settings screen. */
    public static void applySnapshot(Snapshot snapshot) {
        if (Minecraft.getInstance().screen instanceof MusicianConfigScreen screen) {
            screen.snapshot = snapshot;
            screen.waitingForServer = false;
            screen.localStatusKey = "";
            screen.page = Math.min(screen.page, screen.maxPage());
            screen.rebuildWidgets();
        }
    }

    @Override protected void init() {
        usernameInput = null;
        addButton = null;
        previousButton = null;
        nextButton = null;
        removeButtons.clear();
        difficultyButtons.clear();
        int panelLeft = width / 2 - 148;
        int panelTop = height / 2 - 104;
        if (fr.wapiticraft.musicians.CommunitySkinCatalog.externalSkinsEnabled())
            skinTabButton = addRenderableWidget(Button.builder(tabLabel(Tab.SKINS, "screen.wapiticraft_musicians.config.tab_skins"), b -> selectTab(Tab.SKINS))
                .bounds(panelLeft + 12, panelTop + 28, 132, 20).build());
        needsTabButton = addRenderableWidget(Button.builder(tabLabel(Tab.NEEDS, "screen.wapiticraft_musicians.config.tab_needs"), b -> selectTab(Tab.NEEDS))
                .bounds(panelLeft + 12, panelTop + 28, 272, 20).build());

        if (tab == Tab.SKINS) {
            usernameInput = new EditBox(font, panelLeft + 12, panelTop + 70, 188, 20,
                    Component.translatable("screen.wapiticraft_musicians.config.username_hint"));
            usernameInput.setMaxLength(16);
            usernameInput.setHint(Component.translatable("screen.wapiticraft_musicians.config.username_hint"));
            setInitialFocus(usernameInput);
            addRenderableWidget(usernameInput);
            addButton = addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.config.add"), b -> addUsername())
                    .bounds(panelLeft + 205, panelTop + 70, 79, 20).build());

            int start = page * PAGE_SIZE;
            for (int index = start; index < Math.min(snapshot.usernames().size(), start + PAGE_SIZE); index++) {
                String username = snapshot.usernames().get(index);
                int row = index - start;
                removeButtons.add(addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.config.remove"), b -> removeUsername(username))
                        .bounds(panelLeft + 222, panelTop + 98 + row * 18, 62, 17).build()));
            }
            previousButton = addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.config.previous"), b -> {
                page = Math.max(0, page - 1); rebuildWidgets();
            }).bounds(panelLeft + 12, panelTop + 190, 78, 20).build());
            nextButton = addRenderableWidget(Button.builder(Component.translatable("screen.wapiticraft_musicians.config.next"), b -> {
                page = Math.min(maxPage(), page + 1); rebuildWidgets();
            }).bounds(panelLeft + 206, panelTop + 190, 78, 20).build());
        } else {
            int left = panelLeft + 12;
            for (MusicianDifficulty difficulty : MusicianDifficulty.values()) {
                String key = "screen.wapiticraft_musicians.config.difficulty." + difficulty.name().toLowerCase(java.util.Locale.ROOT);
                Component label = Component.translatable(key);
                if (difficulty == snapshot.difficulty()) label = Component.literal("✓ ").append(label);
                difficultyButtons.add(addRenderableWidget(Button.builder(label, b -> setDifficulty(difficulty))
                        .bounds(left, panelTop + 76, 64, 20).build()));
                left += 68;
            }
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 50, panelTop + 212, 100, 20).build());
        updateControlState();
    }

    private void selectTab(Tab selected) {
        if (waitingForServer) return;
        tab = selected;
        rebuildWidgets();
    }

    private Component tabLabel(Tab candidate, String translationKey) {
        Component label = Component.translatable(translationKey);
        return candidate == tab ? Component.literal("✓ ").append(label) : label;
    }

    private void updateControlState() {
        boolean editable = snapshot.editable() && !waitingForServer;
        if (usernameInput != null) usernameInput.setEditable(editable);
        if (addButton != null) addButton.active = editable;
        for (Button button : removeButtons) button.active = editable;
        for (Button button : difficultyButtons) button.active = editable && !button.getMessage().getString().startsWith("✓");
        if (skinTabButton != null) skinTabButton.active = !waitingForServer;
        if (needsTabButton != null) needsTabButton.active = !waitingForServer;
        if (previousButton != null) previousButton.active = page > 0;
        if (nextButton != null) nextButton.active = page < maxPage();
    }

    private int maxPage() { return Math.max(0, (snapshot.usernames().size() - 1) / PAGE_SIZE); }

    private void addUsername() {
        String username = usernameInput.getValue().trim();
        if (!username.matches("[A-Za-z0-9_]{1,16}")) {
            localStatusKey = "screen.wapiticraft_musicians.config.invalid_username";
            return;
        }
        boolean duplicate = snapshot.usernames().stream().anyMatch(existing -> existing.equalsIgnoreCase(username));
        if (duplicate) {
            localStatusKey = "screen.wapiticraft_musicians.config.duplicate_username";
            return;
        }
        if (snapshot.usernames().size() >= 256) {
            localStatusKey = "screen.wapiticraft_musicians.config.list_full";
            return;
        }
        send(new Request(Operation.ADD, username));
        usernameInput.setValue("");
    }

    private void removeUsername(String username) { send(new Request(Operation.REMOVE, username)); }

    private void setDifficulty(MusicianDifficulty difficulty) {
        if (difficulty != snapshot.difficulty()) send(new Request(Operation.SET_DIFFICULTY, "", difficulty));
    }

    private void send(Request request) {
        waitingForServer = true;
        localStatusKey = "screen.wapiticraft_musicians.config.saving";
        rebuildWidgets();
        requestSender.accept(request);
    }

    @Override public void onClose() {
        requestSender.accept(new Request(Operation.CLOSE, ""));
        Minecraft.getInstance().setScreen(parent);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = width / 2 - 148;
        int top = height / 2 - 104;
        graphics.fill(left, top, left + 296, top + 236, 0xFF202024);
        graphics.renderOutline(left, top, 296, 236, 0xFF8B8B8B);
        graphics.fill(left, top, left + 296, top + 2, 0xFF8A6842);
        graphics.drawCenteredString(font, title, width / 2, top + 9, 0xFFFFFF);
        if (tab == Tab.SKINS) {
            graphics.drawString(font, Component.translatable("screen.wapiticraft_musicians.config.skin_usernames"), left + 12, top + 51, 0xFFF5D58A, false);
            graphics.drawString(font, Component.translatable("screen.wapiticraft_musicians.config.count", snapshot.usernames().size(), 256), left + 201, top + 51, 0xFFBEB7A9, false);
            int start = page * PAGE_SIZE;
            for (int i = start; i < Math.min(snapshot.usernames().size(), start + PAGE_SIZE); i++) {
                int rowY = top + 100 + (i - start) * 18;
                graphics.fill(left + 12, rowY, left + 214, rowY + 17, 0xFF302E2A);
                graphics.drawString(font, Component.literal(snapshot.usernames().get(i)), left + 18, rowY + 4, 0xFFE1DCCF, false);
            }
            if (snapshot.usernames().isEmpty()) {
                graphics.drawString(font, Component.translatable("screen.wapiticraft_musicians.config.empty"), left + 14, top + 90, 0xFFB8B8B8, false);
            }
        } else {
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_musicians.config.difficulty_heading"), width / 2, top + 54, 0xFFF5D58A);
            drawWrapped(graphics, Component.translatable("screen.wapiticraft_musicians.config.difficulty_description"), left + 16, top + 109, 264, 0xFFE1DCCF, 3);
            String difficultyKey = "screen.wapiticraft_musicians.config.difficulty." + snapshot.difficulty().name().toLowerCase(java.util.Locale.ROOT);
            graphics.drawCenteredString(font, Component.translatable("screen.wapiticraft_musicians.config.current_difficulty", Component.translatable(difficultyKey)), width / 2, top + 157, 0xFFBEB7A9);
        }
        String status = !localStatusKey.isEmpty() ? localStatusKey : snapshot.statusKey();
        if (status != null && !status.isBlank()) {
            boolean error = status.endsWith("invalid_username") || status.endsWith("duplicate_username")
                    || status.endsWith("list_full") || status.endsWith("username_not_found")
                    || status.endsWith("save_failed") || status.endsWith("not_allowed");
            graphics.drawCenteredString(font, Component.translatable(status), width / 2, top + 174, error ? 0xFFFF8C76 : 0xFF9FCB86);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawWrapped(GuiGraphics graphics, Component component, int x, int y, int maxWidth, int color, int maxLines) {
        var lines = font.split(component, maxWidth);
        for (int i = 0; i < Math.min(maxLines, lines.size()); i++) graphics.drawString(font, lines.get(i), x, y + i * 10, color, false);
    }

    private enum Tab { NEEDS, SKINS }
    public enum Operation { ADD, REMOVE, SET_DIFFICULTY, CLOSE }
    public record Request(Operation operation, String username, MusicianDifficulty difficulty) {
        public Request(Operation operation, String username) { this(operation, username, null); }
    }
    public record Snapshot(List<String> usernames, String statusKey, boolean editable, MusicianDifficulty difficulty) {
        public Snapshot { usernames = List.copyOf(usernames); }
    }
}
