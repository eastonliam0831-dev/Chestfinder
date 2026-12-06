package com.chestfinder;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

/** What we last saw inside one storage block (a double chest is one record). */
public class ChestRecord {
    public String dim;
    public int x, y, z;
    public boolean dbl;
    public String kind = "chest";
    public long time;
    public Map<String, Integer> items = new HashMap<>();

    public BlockPos pos() {
        return new BlockPos(x, y, z);
    }

    public String key() {
        return ChestStore.key(dim, x, y, z);
    }
}
