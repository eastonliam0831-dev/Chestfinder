package com.chestfinder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Search menu. Built only from vanilla widgets so it needs no custom rendering code.
 * In "Take from chest" mode, clicking results ticks them; "Take selected" then grabs them all in one go.
 */
public class ChestSearchScreen extends Screen {
    private String query = "";
    private int page = 0;
    private int perPage = 8;
    private int boxX, boxW;
    private final List<Button> rows = new ArrayList<>();
    private final Map<String, ChestStore.Hit> selected = new LinkedHashMap<>();
    private List<ChestStore.Hit> hits = List.of();
    private Button prev, next, status, takeBtn, allBtn, clearBtn;
    private EditBox box;

    public ChestSearchScreen() {
        super(Component.literal("Chest Finder"));
    }

    private static boolean multiMode() {
        return ModConfig.get().clickAction == 0;
    }

    private static String selKey(ChestStore.Hit h) {
        return h.chest().key() + "|" + h.itemId();
    }

    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        ChestStore.prune(mc);

        boxW = Math.min(360, width - 20);
        boxX = (width - boxW) / 2;
        perPage = Math.max(3, (height - 56 - 58) / 22);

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

        int bw = (boxW - 8) / 3;
        takeBtn = Button.builder(Component.literal("Take selected"), b -> takeSelected())
                .bounds(boxX, by + 22, bw, 20).build();
        allBtn = Button.builder(Component.literal("Select all"), b -> {
            for (ChestStore.Hit h : hits) selected.put(selKey(h), h);
            refresh();
        }).bounds(boxX + bw + 4, by + 22, bw, 20).build();
        clearBtn = Button.builder(Component.literal("Clear"), b -> { selected.clear(); refresh(); })
                .bounds(boxX + (bw + 4) * 2, by + 22, bw, 20).build();
        addRenderableWidget(takeBtn);
        addRenderableWidget(allBtn);
        addRenderableWidget(clearBtn);

        rows.clear();
        refresh();
    }

    private void refresh() {
        Minecraft mc = Minecraft.getInstance();
        for (Button b : rows) removeWidget(b);
        rows.clear();

        hits = query.isBlank()
                ? List.of()
                : ChestStore.search(mc, query, ModConfig.get().showOtherDimensions);
        int pages = Math.max(1, (hits.size() + perPage - 1) / perPage);
        page = Math.max(0, Math.min(page, pages - 1));

        for (int i = 0; i < perPage; i++) {
            int idx = page * perPage + i;
            if (idx >= hits.size()) break;
            ChestStore.Hit h = hits.get(idx);
            Button b = Button.builder(Component.literal(rowText(h)), btn -> click(h, btn))
                    .bounds(boxX, 56 + i * 22, boxW, 20).build();
            rows.add(b);
            addRenderableWidget(b);
        }

        if (query.isBlank()) status.setMessage(Component.literal("Type an item name above"));
        else if (hits.isEmpty()) status.setMessage(Component.literal("Nothing found in scanned chests"));
        else status.setMessage(Component.literal(hits.size() + " results - page " + (page + 1) + "/" + pages));
        prev.active = page > 0;
        next.active = page < pages - 1;
        updateBottom();
    }

    private void updateBottom() {
        boolean multi = multiMode();
        takeBtn.setMessage(Component.literal("Take selected (" + selected.size() + ")"));
        takeBtn.active = multi && !selected.isEmpty();
        allBtn.active = multi && !hits.isEmpty();
        clearBtn.active = multi && !selected.isEmpty();
    }

    private static String label(ChestStore.Hit h) {
        ChestRecord c = h.chest();
        String s = h.name() + " x" + h.count() + "  " + c.x + ", " + c.y + ", " + c.z;
        if (h.sameDim()) s += " (" + (int) h.dist() + "m)";
        else s += " [" + c.dim.substring(c.dim.indexOf(':') + 1) + "]";
        return s;
    }

    private String rowText(ChestStore.Hit h) {
        return (multiMode() ? (selected.containsKey(selKey(h)) ? "[x] " : "[ ] ") : "") + label(h);
    }

    // ---- clicks ----

    private void click(ChestStore.Hit h, Button btn) {
        if (multiMode()) { // tick / untick in place, no rebuild
            String k = selKey(h);
            if (selected.remove(k) == null) selected.put(k, h);
            btn.setMessage(Component.literal(rowText(h)));
            updateBottom();
        } else {
            single(h);
        }
    }

    private void takeSelected() {
        Minecraft mc = Minecraft.getInstance();
        List<ChestStore.Hit> list = new ArrayList<>(selected.values());
        onClose();
        if (mc.player == null) return;
        String problem = ChestFinderClient.requestTakeMany(mc, list);
        mc.player.sendOverlayMessage(Component.literal("[Chest Finder] "
                + (problem == null ? "Taking " + list.size() + " item type(s)..." : problem)));
    }

    /** Give / copy-coords modes: act on one result immediately. */
    private void single(ChestStore.Hit h) {
        Minecraft mc = Minecraft.getInstance();
        ChestRecord c = h.chest();
        String coords = c.x + " " + c.y + " " + c.z;
        mc.keyboardHandler.setClipboard(coords);
        onClose();
        if (mc.player == null) return;

        String where = " [" + c.dim.substring(c.dim.indexOf(':') + 1) + "] at " + coords;
        String msg;
        if (ModConfig.get().clickAction == 1) msg = giveItem(mc, h) + where;
        else msg = h.name() + " x" + h.count() + " in " + c.kind + (c.dbl ? " (double)" : "") + where + " - coords copied";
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
