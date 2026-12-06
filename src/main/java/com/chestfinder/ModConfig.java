package com.chestfinder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

public class ModConfig {
    public boolean recordChests = true;
    public boolean recordBarrels = true;
    public boolean recordShulkers = true;
    public boolean recordOtherStorage = true; // hoppers, furnaces, dispensers, droppers, brewing stands, crafters...
    public boolean showOtherDimensions = true;

    /** What clicking a search result does: 0 = take it out of the chest, 1 = give (creative/command), 2 = copy coords only. */
    public int clickAction = 0;

    /** true = take every item of the selected type from the chest; false = one stack per click. */
    public boolean takeAll = true;

    /** true = automatically open and scan storage blocks near you; false = only ones you open yourself. */
    public boolean autoScan = true;
    public int scanRadius = 4; // 2-4 blocks

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static ModConfig instance;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("chestfinder.json");
    }

    public static ModConfig get() {
        if (instance == null) {
            try {
                if (Files.exists(file())) instance = GSON.fromJson(Files.readString(file()), ModConfig.class);
            } catch (Exception ignored) {}
            if (instance == null) instance = new ModConfig();
        }
        return instance;
    }

    public static void save() {
        try {
            Files.writeString(file(), GSON.toJson(get()));
        } catch (Exception ignored) {}
    }
}
