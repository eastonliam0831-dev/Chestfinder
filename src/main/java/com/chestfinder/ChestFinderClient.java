package com.chestfinder;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public class ChestFinderClient implements ClientModInitializer {
    private static KeyMapping openKey;

    /** The reach the server will actually accept (block interaction range attribute, 4.5 by default). */
    private static double reach(Minecraft mc) {
        return Math.max(4.5, mc.player.blockInteractionRange());
    }

    private static final long RESCAN_MS = 5 * 60 * 1000L;
    private static final long FAIL_MS = 2 * 60 * 1000L;

    // ---- recording session: "I just opened this storage block" ----
    private static BlockPos sessPos, sessOther;
    private static boolean sessDouble;
    private static String sessKind, sessDim;
    private static int sessAge;
    private static boolean sessOpened;
    private static Map<String, Integer> lastItems;

    // ---- take request (clicked a result in TAKE mode) ----
    private static final class TakeRequest {
        BlockPos pos;
        double dist;
        final Map<String, Integer> wants = new LinkedHashMap<>();   // itemId -> amount wanted
        final Map<String, String> names = new HashMap<>();          // itemId -> display name
        final Map<String, Integer> before = new HashMap<>();        // itemId -> count in chest before moving
        int phase, timer;
    }
    private static TakeRequest take;
    private static final ArrayDeque<TakeRequest> takeQueue = new ArrayDeque<>();
    private static final Map<String, Integer> takeTotals = new LinkedHashMap<>(); // display name -> amount really taken
    private static int takeSkipped;

    // ---- auto scan ----
    private static BlockPos scanTarget;
    private static String scanKey;
    private static int scanOpenTimer, scanCooldown;
    private static boolean scanOpened;
    private static final Map<String, Long> scanned = new HashMap<>();
    private static final Map<String, Long> failed = new HashMap<>();

    @Override
    public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("chestfinder", "main"));
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.chestfinder.open", InputConstants.KEY_I, cat));

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            Minecraft mc = Minecraft.getInstance();
            if (player == mc.player) startSession(level, hit.getBlockPos());
            return InteractionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    // ------------------------------------------------------------------ helpers

    private static boolean isAllowed(Block b) {
        ModConfig c = ModConfig.get();
        if (b instanceof ChestBlock) return c.recordChests;
        if (b instanceof BarrelBlock) return c.recordBarrels;
        if (b instanceof ShulkerBoxBlock) return c.recordShulkers;
        return c.recordOtherStorage;
    }

    private static BlockPos canonicalPos(Level level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.getBlock() instanceof ChestBlock && st.hasProperty(ChestBlock.TYPE) && st.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos o = pos.relative(ChestBlock.getConnectedDirection(st));
            return o.asLong() < pos.asLong() ? o : pos;
        }
        return pos;
    }

    private static boolean startSession(Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof BaseContainerBlockEntity)) return false;
        BlockState st = level.getBlockState(pos);
        Block b = st.getBlock();
        if (!isAllowed(b)) return false;

        sessKind = BuiltInRegistries.BLOCK.getKey(b).getPath();
        sessDim = ChestStore.dimOf(level);
        sessPos = pos;
        sessOther = null;
        sessDouble = false;
        if (b instanceof ChestBlock && st.hasProperty(ChestBlock.TYPE) && st.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = pos.relative(ChestBlock.getConnectedDirection(st));
            sessDouble = true;
            sessOther = other;
            if (other.asLong() < pos.asLong()) { sessPos = other; sessOther = pos; }
        }
        sessAge = 0;
        sessOpened = false;
        lastItems = null;
        return true;
    }

    /** Sends a real "right click" on the block, exactly like the player doing it. */
    private static void openBlock(Minecraft mc, BlockPos pos) {
        startSession(mc.level, pos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
    }

    private static void msg(Minecraft mc, String s) {
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("[Chest Finder] " + s));
    }

    private static String idOf(ItemStack st) {
        return BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
    }

    private static Map<String, Integer> snapshot(Minecraft mc, AbstractContainerMenu menu) {
        Map<String, Integer> items = new HashMap<>();
        for (Slot slot : menu.slots) {
            if (slot.container == mc.player.getInventory()) continue;
            ItemStack st = slot.getItem();
            if (st.isEmpty()) continue;
            items.merge(idOf(st), st.getCount(), Integer::sum);
        }
        return items;
    }

    // ------------------------------------------------------------------ public: take an item out of a chest

    /** Returns null if the take was started, otherwise the reason it could not be. */
    public static String requestTake(Minecraft mc, ChestStore.Hit h) {
        return requestTakeMany(mc, List.of(h));
    }

    /** Queues one trip per chest and takes every selected item out of it. Null = started, otherwise the problem. */
    public static String requestTakeMany(Minecraft mc, List<ChestStore.Hit> hits) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return "Not in a world";
        if (take != null || !takeQueue.isEmpty() || scanTarget != null) return "Busy - try again in a moment";
        if (hits.isEmpty()) return "Nothing selected";

        double reach = reach(mc);
        Vec3 eye = mc.player.getEyePosition();
        Map<String, TakeRequest> byChest = new LinkedHashMap<>();
        int far = 0, otherDim = 0;
        for (ChestStore.Hit h : hits) {
            if (!h.sameDim()) { otherDim++; continue; }
            ChestRecord c = h.chest();
            double d = eye.distanceTo(Vec3.atCenterOf(c.pos()));
            if (d > reach) { far++; continue; }
            TakeRequest t = byChest.get(c.key());
            if (t == null) {
                t = new TakeRequest();
                t.pos = c.pos();
                t.dist = d;
                byChest.put(c.key(), t);
            }
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(h.itemId()));
            int want = ModConfig.get().takeAll
                    ? Math.max(1, h.count())
                    : Math.max(1, Math.min(h.count(), new ItemStack(item).getMaxStackSize()));
            t.wants.put(h.itemId(), want);
            t.names.put(h.itemId(), h.name());
        }
        if (byChest.isEmpty()) {
            if (far > 0) return "Out of reach (your reach is " + (int) reach + "m - raise it in Mod Menu)";
            return "That is in another dimension";
        }

        List<TakeRequest> sorted = new ArrayList<>(byChest.values());
        sorted.sort(Comparator.comparingDouble(t -> t.dist));
        takeQueue.addAll(sorted);
        takeTotals.clear();
        takeSkipped = far + otherDim;
        return null;
    }

    private static void finishTake(Minecraft mc) {
        take = null;
        if (!takeQueue.isEmpty()) return; // more chests to visit
        if (takeTotals.isEmpty()) {
            msg(mc, "Nothing was taken (inventory full, or the items were already gone)");
        } else {
            StringBuilder sb = new StringBuilder("Took ");
            boolean first = true;
            for (Map.Entry<String, Integer> e : takeTotals.entrySet()) {
                if (!first) sb.append(", ");
                sb.append(e.getValue()).append("x ").append(e.getKey());
                first = false;
            }
            if (takeSkipped > 0) sb.append(" (").append(takeSkipped).append(" skipped)");
            msg(mc, sb.toString());
        }
        takeTotals.clear();
        takeSkipped = 0;
    }

    // ------------------------------------------------------------------ tick

    private void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            take = null;
            scanTarget = null;
            return;
        }
        Screen sc = mc.gui.screen();
        while (openKey.consumeClick()) {
            if (sc == null) {
                mc.gui.setScreen(new ChestSearchScreen());
                sc = mc.gui.screen();
            }
        }

        AbstractContainerMenu menu = null;
        if (sc instanceof AbstractContainerScreen<?> acs && !(acs.getMenu() instanceof InventoryMenu)) menu = acs.getMenu();

        if (sessPos != null) tickSession(mc, menu);

        if (menu != null) tickInContainer(mc, menu, sc);
        else tickOutside(mc, sc);
    }

    private void tickSession(Minecraft mc, AbstractContainerMenu menu) {
        if (menu != null) {
            sessOpened = true;
            lastItems = snapshot(mc, menu);
            return;
        }
        if (sessOpened && lastItems != null) {
            ChestRecord r = new ChestRecord();
            r.dim = sessDim;
            r.x = sessPos.getX();
            r.y = sessPos.getY();
            r.z = sessPos.getZ();
            r.dbl = sessDouble;
            r.kind = sessKind;
            r.time = System.currentTimeMillis();
            r.items = lastItems;
            ChestStore.put(mc, r, sessOther);
            ChestStore.save(mc);
            scanned.put(r.key(), r.time);
            sessPos = null;
            sessOpened = false;
        } else if (++sessAge > 100 && !sessOpened) {
            sessPos = null; // right-click never opened anything
        }
    }

    private void tickInContainer(Minecraft mc, AbstractContainerMenu menu, Screen sc) {
        TakeRequest t = take;
        if (t != null) {
            t.timer++;
            if (t.phase == 0) { t.phase = 1; t.timer = 0; return; }

            if (t.phase == 1 && t.timer >= 4) { // contents have synced - shift-click every wanted item out
                int movedTotal = 0;
                for (Map.Entry<String, Integer> e : t.wants.entrySet()) {
                    String id = e.getKey();
                    int before = 0;
                    for (Slot s : menu.slots) {
                        if (s.container == mc.player.getInventory()) continue;
                        ItemStack st = s.getItem();
                        if (!st.isEmpty() && idOf(st).equals(id)) before += st.getCount();
                    }
                    t.before.put(id, before);
                    int taken = 0;
                    for (Slot s : menu.slots) {
                        if (taken >= e.getValue()) break;
                        if (s.container == mc.player.getInventory()) continue;
                        ItemStack st = s.getItem();
                        if (st.isEmpty() || !idOf(st).equals(id)) continue;
                        int cnt = st.getCount();
                        mc.gameMode.handleContainerInput(menu.containerId, s.index, 0, ContainerInput.QUICK_MOVE, mc.player);
                        taken += cnt;
                    }
                    movedTotal += taken;
                }
                if (movedTotal == 0) {
                    sc.onClose();
                    finishTake(mc);
                } else {
                    t.phase = 2;
                    t.timer = 0;
                }
            } else if (t.phase == 2 && t.timer >= 6) { // let the server confirm, then count what really moved
                for (Map.Entry<String, Integer> e : t.before.entrySet()) {
                    int after = lastItems != null ? lastItems.getOrDefault(e.getKey(), 0) : e.getValue();
                    int got = Math.max(0, e.getValue() - after);
                    if (got > 0) takeTotals.merge(t.names.get(e.getKey()), got, Integer::sum);
                }
                sc.onClose();
                finishTake(mc);
            }
            return;
        }

        if (scanTarget != null) {
            scanOpened = true;
            if (++scanOpenTimer >= 4) { // snapshot has been recorded by tickSession
                scanned.put(scanKey, System.currentTimeMillis());
                scanTarget = null;
                scanOpened = false;
                sc.onClose();
            }
        }
    }

    private void tickOutside(Minecraft mc, Screen sc) {
        long now = System.currentTimeMillis();

        if (take != null) {
            if (take.phase > 0 || ++take.timer > 30) {
                if (take.phase == 0) takeSkipped++; // could not open it
                finishTake(mc);
            }
            return;
        }
        if (!takeQueue.isEmpty()) {
            if (sessPos == null) { // wait until the previous chest has been recorded
                take = takeQueue.poll();
                openBlock(mc, take.pos);
            }
            return;
        }

        if (scanTarget != null) {
            if (scanOpened || ++scanOpenTimer > 30) {
                if (!scanOpened) failed.put(scanKey, now);
                scanTarget = null;
                scanOpened = false;
            }
            return;
        }

        ModConfig c = ModConfig.get();
        if (!c.autoScan || sc != null || sessPos != null) return;
        if (mc.player.isSpectator() || mc.player.isShiftKeyDown() || mc.player.isUsingItem()) return;
        if (++scanCooldown < 10) return;
        scanCooldown = 0;

        BlockPos target = findScanTarget(mc);
        if (target != null) {
            scanTarget = target;
            scanOpenTimer = 0;
            scanOpened = false;
            openBlock(mc, target);
        }
    }

    private static BlockPos findScanTarget(Minecraft mc) {
        Level level = mc.level;
        BlockPos center = mc.player.blockPosition();
        double reach = reach(mc);
        int r = Math.max(1, Math.min((int) Math.ceil(reach), Math.min(8, ModConfig.get().scanRadius)));
        Vec3 eye = mc.player.getEyePosition();
        String dim = ChestStore.dimOf(level);
        long now = System.currentTimeMillis();

        BlockPos best = null;
        String bestKey = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r, r))) {
            if (!(level.getBlockEntity(p) instanceof BaseContainerBlockEntity)) continue;
            if (!isAllowed(level.getBlockState(p).getBlock())) continue;
            double d = eye.distanceTo(Vec3.atCenterOf(p));
            if (d > reach || d >= bestD) continue;
            BlockPos canon = canonicalPos(level, p);
            String key = ChestStore.key(dim, canon.getX(), canon.getY(), canon.getZ());
            Long ts = scanned.get(key);
            if (ts != null && now - ts < RESCAN_MS) continue;
            Long fs = failed.get(key);
            if (fs != null && now - fs < FAIL_MS) continue;
            bestD = d;
            best = p.immutable();
            bestKey = key;
        }
        scanKey = bestKey;
        return best;
    }
}
