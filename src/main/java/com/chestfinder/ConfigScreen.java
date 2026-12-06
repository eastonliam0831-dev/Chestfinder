package com.chestfinder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** Settings screen opened from Mod Menu. */
public class ConfigScreen extends Screen {
    private static final String[] CLICK = {"Take from chest", "Give (creative / /give)", "Copy coords only"};
    private static final String[] SCAN = {"MANUAL (only chests I open)", "AUTO (nearby chests)"};
    private static final String[] RADIUS = {"2 blocks", "3 blocks", "4 blocks"};

    private final Screen parent;

    public ConfigScreen(Screen parent) {
        super(Component.literal("Chest Finder Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ModConfig c = ModConfig.get();
        int w = Math.min(190, (width - 30) / 2);
        int x1 = width / 2 - w - 5, x2 = width / 2 + 5;
        int y = Math.max(10, height / 4 - 30);

        toggle(x1, y, w, "Record chests", () -> c.recordChests, v -> c.recordChests = v);
        toggle(x1, y + 24, w, "Record barrels", () -> c.recordBarrels, v -> c.recordBarrels = v);
        toggle(x1, y + 48, w, "Record shulker boxes", () -> c.recordShulkers, v -> c.recordShulkers = v);
        toggle(x1, y + 72, w, "Other storage (hopper...)", () -> c.recordOtherStorage, v -> c.recordOtherStorage = v);
        toggle(x1, y + 96, w, "Show other dimensions", () -> c.showOtherDimensions, v -> c.showOtherDimensions = v);

        cycle(x2, y, w, "Click", CLICK, () -> c.clickAction, v -> c.clickAction = v);
        cycle(x2, y + 24, w, "Scan", SCAN, () -> c.autoScan ? 1 : 0, v -> c.autoScan = v == 1);
        cycle(x2, y + 48, w, "Scan radius", RADIUS, () -> Math.max(2, Math.min(4, c.scanRadius)) - 2, v -> c.scanRadius = v + 2);

        Button clear = Button.builder(Component.literal("Clear saved chests (this world)"), b -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) ChestStore.clear(mc);
        }).bounds(x1, y + 132, w * 2 + 10, 20).build();
        clear.active = Minecraft.getInstance().level != null;
        addRenderableWidget(clear);

        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(x1, y + 156, w * 2 + 10, 20).build());
    }

    private void toggle(int x, int y, int w, String label, Supplier<Boolean> get, Consumer<Boolean> set) {
        addRenderableWidget(Button.builder(Component.literal(label + ": " + (get.get() ? "ON" : "OFF")), b -> {
            set.accept(!get.get());
            b.setMessage(Component.literal(label + ": " + (get.get() ? "ON" : "OFF")));
        }).bounds(x, y, w, 20).build());
    }

    private void cycle(int x, int y, int w, String label, String[] names, Supplier<Integer> get, Consumer<Integer> set) {
        addRenderableWidget(Button.builder(Component.literal(label + ": " + names[get.get()]), b -> {
            set.accept((get.get() + 1) % names.length);
            b.setMessage(Component.literal(label + ": " + names[get.get()]));
        }).bounds(x, y, w, 20).build());
    }

    @Override
    public void onClose() {
        ModConfig.save();
        Minecraft.getInstance().gui.setScreen(parent);
    }
}
