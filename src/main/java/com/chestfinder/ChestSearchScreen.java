package com.chestfinder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Search menu. Built only from vanilla widgets so it needs no custom rendering code. */
public class ChestSearchScreen extends Screen {
    private String query = "";
    private int page = 0;
    private int perPage = 8;
    private int boxX, boxW;
    private final List<Button> rows = new ArrayList<>();
    private Button prev, next, status;
    private EditBox box;

    public ChestSearchScreen() {
        super(Component.literal("Chest Finder"));
    }

    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        ChestStore.prune(mc);

        boxW = Math.min(360, width - 20);
        boxX = (width - boxW) / 2;
        perPage = Math.max(3, (height - 56 - 34) / 22);

        box = new EditBox(font, boxX, 24, boxW, 20, Component.literal("Search"));
        box.setHint(Component.literal("Search items, e.g. diamond"));
        box.setMaxLength(64);
        box.setValue(query);
        box.setResponder(s -> { query = s; page = 0; refresh(); });
        addRenderableWidget(box);
        setInitialFocus(box);

        int by = 56 + perPage * 22 + 2;
        prev = Button.builder(Component.literal("<"), b -> { page--; refresh(); }).bounds(boxX, by, 30, 20).build();
        next = Button.builder(Component.literal(">"), b -> { page++; refresh(); }).bounds(boxX + boxW - 30, by, 30, 20).build();
        status = Button.builder(Component.empty(), b -> {}).bounds(boxX + 34, by, boxW - 68, 20).build();
        status.active = false;
        addRenderableWidget(prev);
        addRenderableWidget(next);
        addRenderableWidget(status);

        rows.clear();
        refresh();
    }

    private void refresh() {
        Minecraft mc = Minecraft.getInstance();
        for (Button b : rows) removeWidget(b);
        rows.clear();

        List<ChestStore.Hit> hits = query.isBlank()
                ? List.of()
                : ChestStore.search(mc, query, ModConfig.get().showOtherDimensions);
        int pages = Math.max(1, (hits.size() + perPage - 1) / perPage);
        page = Math.max(0, Math.min(page, pages - 1));

        for (int i = 0; i < perPage; i++) {
            int idx = page * perPage + i;
            if (idx >= hits.size()) break;
            ChestStore.Hit h = hits.get(idx);
            Button b = Button.builder(Component.literal(label(h)), btn -> select(h))
                    .bounds(boxX, 56 + i * 22, boxW, 20).build();
            rows.add(b);
            addRenderableWidget(b);
        }

        if (query.isBlank()) status.setMessage(Component.literal("Type an item name above"));
        else if (hits.isEmpty()) status.setMessage(Component.literal("Nothing found in opened chests"));
        else status.setMessage(Component.literal(hits.size() + " results - page " + (page + 1) + "/" + pages));
        prev.active = page > 0;
        next.active = page < pages - 1;
    }

    private static String label(ChestStore.Hit h) {
        ChestRecord c = h.chest();
        String s = h.name() + " x" + h.count() + "  " + c.x + ", " + c.y + ", " + c.z;
        if (h.sameDim()) s += " (" + (int) h.dist() + "m)";
        else s += " [" + c.dim.substring(c.dim.indexOf(':') + 1) + "]";
        return s;
    }

    private void select(ChestStore.Hit h) {
        Minecraft mc = Minecraft.getInstance();
        ChestRecord c = h.chest();
        String coords = c.x + " " + c.y + " " + c.z;
        mc.keyboardHandler.setClipboard(coords);
        onClose();
        if (mc.player == null) return;

        String where = " [" + c.dim.substring(c.dim.indexOf(':') + 1) + "] at " + coords;
        String msg;
        switch (ModConfig.get().clickAction) {
            case 0 -> {
                String problem = ChestFinderClient.requestTake(mc, h);
                msg = problem == null ? "Taking " + h.name() + " out of the chest..."
                                      : problem + " -" + where + " (coords copied)";
            }
            case 1 -> msg = giveItem(mc, h) + where;
            default -> msg = h.name() + " x" + h.count() + " in " + c.kind + (c.dbl ? " (double)" : "") + where + " - coords copied";
        }
        mc.player.sendOverlayMessage(Component.literal("[Chest Finder] " + msg));
    }

    /** Gives one stack (or the amount the chest holds, if smaller). Creative: direct; otherwise /give. */
    private static String giveItem(Minecraft mc, ChestStore.Hit h) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(h.itemId()));
        int amount = Math.max(1, Math.min(h.count(), new ItemStack(item).getMaxStackSize()));

        if (mc.player.isCreative() && mc.gameMode != null) {
            for (int i = 0; i < 36; i++) {
                if (mc.player.getInventory().getItem(i).isEmpty()) {
                    int menuSlot = i < 9 ? 36 + i : i; // hotbar slots are 36-44 in the inventory menu
                    ItemStack stack = new ItemStack(item, amount);
                    // Set it locally first (like the vanilla creative screen) so it shows up right away,
                    // then tell the server.
                    mc.player.inventoryMenu.getSlot(menuSlot).setByPlayer(stack);
                    mc.gameMode.handleCreativeModeItemAdd(stack, menuSlot);
                    return "Gave " + amount + "x " + h.name();
                }
            }
            return "Inventory full - could not give " + h.name();
        }

        mc.player.connection.sendCommand("give @s " + h.itemId() + " " + amount);
        return "Ran /give for " + amount + "x " + h.name() + " (needs operator)";
    }
}
