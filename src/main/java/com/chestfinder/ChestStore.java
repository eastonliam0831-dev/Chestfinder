package com.chestfinder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** In-memory + on-disk storage of everything the player has seen inside containers. Per world / server. */
public final class ChestStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, ChestRecord>>() {}.getType();
    private static final Map<String, String> NAMES = new HashMap<>();

    private static Map<String, ChestRecord> records = new HashMap<>();
    private static String loadedKey = null;

    private ChestStore() {}

    public record Hit(ChestRecord chest, String itemId, String name, int count, double dist, boolean sameDim) {}

    // ---------- helpers ----------

    public static String key(String dim, int x, int y, int z) {
        return dim + "|" + x + "|" + y + "|" + z;
    }

    public static String dimOf(Level level) {
        String s = level.dimension().toString(); // ResourceKey[minecraft:dimension / minecraft:overworld]
        int i = s.indexOf("/ ");
        int j = s.lastIndexOf(']');
        return (i >= 0 && j > i) ? s.substring(i + 2, j).trim() : s;
    }

    public static boolean isContainerBlock(Block b) {
        return b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock;
    }

    private static String worldKey(Minecraft mc) {
        String k;
        ServerData sd = mc.getCurrentServer();
        if (sd != null) k = "mp_" + sd.ip;
        else if (mc.getSingleplayerServer() != null) k = "sp_" + mc.getSingleplayerServer().getWorldData().getLevelName();
        else k = "unknown";
        return k.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("chestfinder");
    }

    private static void ensureLoaded(Minecraft mc) {
        String wk = worldKey(mc);
        if (wk.equals(loadedKey)) return;
        loadedKey = wk;
        records = new HashMap<>();
        try {
            Path f = dir().resolve(wk + ".json");
            if (Files.exists(f)) {
                Map<String, ChestRecord> m = GSON.fromJson(Files.readString(f), MAP_TYPE);
                if (m != null) records = m;
            }
        } catch (Exception ignored) {}
    }

    public static void save(Minecraft mc) {
        ensureLoaded(mc);
        try {
            Files.createDirectories(dir());
            Files.writeString(dir().resolve(loadedKey + ".json"), GSON.toJson(records));
        } catch (Exception ignored) {}
    }

    // ---------- mutation ----------

    public static void put(Minecraft mc, ChestRecord r, BlockPos otherHalf) {
        ensureLoaded(mc);
        if (otherHalf != null) records.remove(key(r.dim, otherHalf.getX(), otherHalf.getY(), otherHalf.getZ()));
        records.put(r.key(), r);
    }

    public static void clear(Minecraft mc) {
        ensureLoaded(mc);
        records.clear();
        save(mc);
    }

    /** Forget storage blocks that are in loaded chunks but are no longer chests/barrels/shulkers. */
    public static void prune(Minecraft mc) {
        if (mc.level == null) return;
        ensureLoaded(mc);
        String dim = dimOf(mc.level);
        boolean changed = records.values().removeIf(r -> {
            if (!r.dim.equals(dim)) return false;
            BlockPos p = r.pos();
            return mc.level.hasChunkAt(p) && !isContainerBlock(mc.level.getBlockState(p).getBlock());
        });
        if (changed) save(mc);
    }

    // ---------- search ----------

    private static String nameOf(String id) {
        return NAMES.computeIfAbsent(id, k -> {
            try {
                Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(k));
                return new ItemStack(item).getHoverName().getString();
            } catch (Exception e) {
                return k;
            }
        });
    }

    public static List<Hit> search(Minecraft mc, String query, boolean includeOtherDims) {
        ensureLoaded(mc);
        List<Hit> out = new ArrayList<>();
        if (mc.player == null || mc.level == null) return out;
        String[] tokens = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        String dim = dimOf(mc.level);
        BlockPos me = mc.player.blockPosition();

        for (ChestRecord r : records.values()) {
            boolean same = r.dim.equals(dim);
            if (!same && !includeOtherDims) continue;
            double dist = same ? Math.sqrt(r.pos().distSqr(me)) : Double.MAX_VALUE;
            for (Map.Entry<String, Integer> e : r.items.entrySet()) {
                String name = nameOf(e.getKey());
                String id = e.getKey();
                String hay = (name + " " + id.substring(id.indexOf(':') + 1).replace('_', ' ')).toLowerCase(Locale.ROOT);
                boolean ok = true;
                for (String t : tokens) if (!hay.contains(t)) { ok = false; break; }
                if (ok) out.add(new Hit(r, id, name, e.getValue(), dist, same));
            }
        }
        out.sort(Comparator.comparingDouble(Hit::dist).thenComparing(Hit::name));
        return out;
    }
}
