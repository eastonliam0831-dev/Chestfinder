package com.chestfinder;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.HashMap;
import java.util.Map;

public class ChestFinderClient implements ClientModInitializer {
    private static KeyMapping openKey;

    // current "I just right-clicked this container" session
    private static BlockPos sessPos, sessOther;
    private static boolean sessDouble;
    private static String sessKind, sessDim;
    private static int sessAge;
    private static boolean sessOpened;
    private static Map<String, Integer> lastItems;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("chestfinder", "main"));
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.chestfinder.open", InputConstants.KEY_I, cat));

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            Minecraft mc = Minecraft.getInstance();
            if (player != mc.player) return InteractionResult.PASS; // ignore integrated-server thread
            BlockPos pos = hit.getBlockPos();
            BlockState st = level.getBlockState(pos);
            Block b = st.getBlock();
            ModConfig c = ModConfig.get();
            String kind = null;
            if (level.getBlockEntity(pos) instanceof BaseContainerBlockEntity) {
                boolean allowed;
                if (b instanceof ChestBlock) allowed = c.recordChests;
                else if (b instanceof BarrelBlock) allowed = c.recordBarrels;
                else if (b instanceof ShulkerBoxBlock) allowed = c.recordShulkers;
                else allowed = c.recordOtherStorage;
                if (allowed) kind = BuiltInRegistries.BLOCK.getKey(b).getPath();
            }
            if (kind != null) {
                sessKind = kind;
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
            }
            return InteractionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;

        while (openKey.consumeClick()) {
            if (mc.gui.screen() == null) mc.gui.setScreen(new ChestSearchScreen());
        }

        if (sessPos == null) return;

        if (mc.gui.screen() instanceof AbstractContainerScreen<?> s) {
            AbstractContainerMenu menu = s.getMenu();
            if (!(menu instanceof InventoryMenu)) {
                sessOpened = true;
                lastItems = snapshot(mc, menu);
                return;
            }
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
            sessPos = null;
        } else if (++sessAge > 100 && !sessOpened) {
            sessPos = null; // right-click never opened a container
        }
    }

    private static Map<String, Integer> snapshot(Minecraft mc, AbstractContainerMenu menu) {
        Map<String, Integer> items = new HashMap<>();
        for (Slot slot : menu.slots) {
            if (slot.container == mc.player.getInventory()) continue;
            ItemStack st = slot.getItem();
            if (st.isEmpty()) continue;
            items.merge(BuiltInRegistries.ITEM.getKey(st.getItem()).toString(), st.getCount(), Integer::sum);
        }
        return items;
    }
}
