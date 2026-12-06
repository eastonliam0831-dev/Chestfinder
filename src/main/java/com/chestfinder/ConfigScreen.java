package com.chestfinder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** Settings screen opened from Mod Menu. */
public class ConfigScreen extends Screen {
    private final Screen parent;

    public ConfigScreen(Screen parent) {
        super(Component.literal("Chest Finder Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ModConfig c = ModConfig.get();
        int w = 260, x = (width - w) / 2, y = Math.max(10, height / 4 - 30);
        toggle(x, y, w, "Record chests", () -> c.recordChests, v -> c.recordChests = v);
        toggle(x, y + 24, w, "Record barrels", () -> c.recordBarrels, v -> c.recordBarrels = v);
        toggle(x, y + 48, w, "Record shulker boxes", () -> c.recordShulkers, v -> c.recordShulkers = v);
        toggle(x, y + 72, w, "Record other storage (hopper, furnace...)", () -> c.recordOtherStorage, v -> c.recordOtherStorage = v);
        toggle(x, y + 96, w, "Show other dimensions", () -> c.showOtherDimensions, v -> c.showOtherDimensions = v);

        toggle(x, y + 120, w, "Give item on click", () -> c.giveOnClick, v -> c.giveOnClick = v);

        Button clear = Button.builder(Component.literal("Clear saved chests (this world)"), b -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) ChestStore.clear(mc);
        }).bounds(x, y + 152, w, 20).build();
        clear.active = Minecraft.getInstance().level != null;
        addRenderableWidget(clear);

        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(x, y + 182, w, 20).build());
    }

    private void toggle(int x, int y, int w, String label, Supplier<Boolean> get, Consumer<Boolean> set) {
        addRenderableWidget(Button.builder(text(label, get.get()), b -> {
            set.accept(!get.get());
            b.setMessage(text(label, get.get()));
        }).bounds(x, y, w, 20).build());
    }

    private static Component text(String label, boolean on) {
        return Component.literal(label + ": " + (on ? "ON" : "OFF"));
    }

    @Override
    public void onClose() {
        ModConfig.save();
        Minecraft.getInstance().gui.setScreen(parent);
    }
}
