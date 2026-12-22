package com.mrlacar.terrains.worldgen.caves;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

public final class CaveTable {
    public static final String RESOURCE = "/data/terrains/cave_table/overworld.json";
    public static final float FIRST_MARKER = 40.0f;
    public static final float MARKER_STEP = 10.0f;
    public static final float MARKER_HALF_WIDTH = 1.4f;
    public static final int UPPER = 0;
    public static final int DEEP = 1;
    public static final int BOTTOM = 2;
    public static final String[] LAYER_NAMES = {"upper", "deep", "bottom"};
    public static final int MAX_TYPES = 31;
    public static final int SURFACE_SAMPLE_Y = 320;

    private static final Set<String> TOP_KEYS = Set.of("about", "cell_size", "cell_warp", "edge_fade", "min_depth", "deep_below_y",
            "bottom_below_y", "layers", "below_volcanoes", "shapes", "caverns");
    private static final Set<String> LAYER_KEYS = Set.of("cells", "types", "below_surface");
    private static final Set<String> CLAIM_KEYS = Set.of("biome", "surface", "cells", "whole_cell", "spread");
    public static final int VOTE_MAJORITY = 3;
    private static final Set<String> SHAPE_KEYS = Set.of("room_chance", "room_size", "room_height", "tunnels", "length", "width", "height",
            "wiggle", "pitch", "floor", "roof", "lava_depth", "fissures");
    private static final Set<String> CAVERN_KEYS = Set.of("spacing", "sinkhole_flatness_below", "sinkhole_ground_above", "sinkhole_depth_below", "biomes");
    private static final Set<String> CAVERN_TYPE_KEYS = Set.of("chance", "width", "height", "sinkholes", "spacing", "floor", "shrink_to", "pillars",
            "ledges", "waterfalls", "dry", "lake", "wells", "into", "locate", "giant_mushrooms", "mushroom_trees");

    private static CaveTable loaded;

    private final int cellSize;
    private final float cellWarp;
    private final float edgeFade;
    private final float minDepth;
    private final int deepBelowY;
    private final int bottomBelowY;
    private final List<ResourceKey<Biome>> biomes;
    private final Layer[] layers;
    private final int[] volcanoStack;
    private final CaveShape[] shapes;
    private final Caverns caverns;
    private final int spread;
    private final Set<ResourceKey<Biome>> perColumn;

    private CaveTable(int cellSize, float cellWarp, float edgeFade, float minDepth, int deepBelowY, int bottomBelowY,
                      List<ResourceKey<Biome>> biomes, Layer[] layers, int[] volcanoStack, CaveShape[] shapes, Caverns caverns) {
        int widest = 0;
        Set<ResourceKey<Biome>> columns = new LinkedHashSet<>();
        for (Layer layer : layers) {
            for (Claim claim : layer.claims()) {
                if (claim.wholeCell()) {
                    widest = Math.max(widest, claim.spread());
                } else {
                    columns.addAll(claim.surfaces());
                }
            }
        }
        this.spread = widest;
        this.perColumn = Set.copyOf(columns);
        this.cellSize = cellSize;
        this.cellWarp = cellWarp;
        this.edgeFade = edgeFade;
        this.minDepth = minDepth;
        this.deepBelowY = deepBelowY;
        this.bottomBelowY = bottomBelowY;
        this.biomes = biomes;
        this.layers = layers;
        this.volcanoStack = volcanoStack;
        this.shapes = shapes;
        this.caverns = caverns;
    }

    public record Cavern(ResourceKey<Biome> biome, float chance, int minWidth, int maxWidth, int smallest, int minHeight, int maxHeight, float sinkholes,
                         int spacing, int floorLow, int floorHigh, int[] pillars, int[] ledges, int[] waterfalls, boolean dry, boolean perCell,
                         float lakeMin, float lakeMax, boolean wells, int[] types, List<ResourceKey<Biome>> into, boolean locate, int[] giants,
                         int[] trees) {
        public boolean takes(int type) {
            for (int own : types) {
                if (own == type) {
                    return true;
                }
            }
            return false;
        }

        public boolean fixedFloor() {
            return floorLow != Integer.MIN_VALUE;
        }

        public boolean oasis() {
            return lakeMax > 0;
        }
    }

    public record Caverns(int spacing, float sinkholeFlatness, int sinkholeGround, int sinkholeDepth, Cavern[] byIndex, int widest, int[] spacings) {
        public int widest(int grid) {
            int widest = 0;
            for (Cavern kind : byIndex) {
                if (kind != null && kind.spacing() == grid) {
                    widest = Math.max(widest, kind.maxWidth());
                }
            }
            return widest;
        }

        @Nullable
        public Cavern get(int index) {
            return index > 0 && index < byIndex.length ? byIndex[index] : null;
        }

        public boolean any() {
            return widest > 0;
        }

        public boolean perCell(int grid) {
            for (Cavern kind : byIndex) {
                if (kind != null && kind.perCell() && kind.spacing() == grid) {
                    return true;
                }
            }
            return false;
        }

        public boolean wells(int grid) {
            for (Cavern kind : byIndex) {
                if (kind != null && kind.wells() && kind.spacing() == grid) {
                    return true;
                }
            }
            return false;
        }
    }

    public record Claim(int type, Set<ResourceKey<Biome>> surfaces, float cells, boolean wholeCell, int spread) {
        boolean votes(ResourceKey<Biome>[] cell) {
            int count = 0;
            for (ResourceKey<Biome> surface : cell) {
                if (surfaces.contains(surface)) {
                    count++;
                }
            }
            return count >= VOTE_MAJORITY;
        }
    }

    public record Layer(float cells, int[] types, float[] upTo, List<Claim> claims, float claimReach, float wholeReach) {
        public int whole(double u, Supplier<ResourceKey<Biome>[]> cell) {
            if (u < wholeReach) {
                for (Claim claim : claims) {
                    if (claim.wholeCell() && claim.votes(cell.get())) {
                        return u < claim.cells() ? claim.type() : 0;
                    }
                }
            }
            return 0;
        }

        int pick(double u, Supplier<ResourceKey<Biome>> surface, Supplier<ResourceKey<Biome>[]> cell, Set<ResourceKey<Biome>> perColumn) {
            if (u < wholeReach) {
                for (Claim claim : claims) {
                    if (claim.wholeCell() && claim.votes(cell.get())) {
                        if (!perColumn.isEmpty() && perColumn.contains(surface.get())) {
                            break;
                        }
                        return u < claim.cells() ? claim.type() : 0;
                    }
                }
            }
            if (u < claimReach) {
                ResourceKey<Biome> above = null;
                boolean listed = false;
                for (Claim claim : claims) {
                    if (claim.wholeCell()) {
                        continue;
                    }
                    if (above == null) {
                        above = surface.get();
                    }
                    if (claim.surfaces().contains(above)) {
                        if (u < claim.cells()) {
                            return claim.type();
                        }
                        listed = true;
                    }
                }
                if (listed) {
                    return 0;
                }
            }
            if (u >= cells || types.length == 0) {
                return 0;
            }
            double t = u / cells;
            for (int i = 0; i < types.length; i++) {
                if (t < upTo[i]) {
                    return types[i];
                }
            }
            return types[types.length - 1];
        }
    }

    public int cellSize() {
        return cellSize;
    }

    public float cellWarp() {
        return cellWarp;
    }

    public float edgeFade() {
        return edgeFade;
    }

    public float minDepth() {
        return minDepth;
    }

    public int deepBelowY() {
        return deepBelowY;
    }

    public int bottomBelowY() {
        return bottomBelowY;
    }

    public List<ResourceKey<Biome>> biomes() {
        return biomes;
    }

    public Caverns caverns() {
        return caverns;
    }

    public CaveShape shape(int index) {
        return shapes[index];
    }

    public Layer layer(int layer) {
        return layers[layer];
    }

    public ResourceKey<Biome> biome(int index) {
        return biomes.get(index - 1);
    }

    public int index(ResourceKey<Biome> biome) {
        return biomes.indexOf(biome) + 1;
    }

    public float marker(int index) {
        return FIRST_MARKER + MARKER_STEP * (index - 1);
    }

    public int indexOfMarker(double weirdness) {
        double steps = (weirdness - FIRST_MARKER) / MARKER_STEP;
        int index = (int) Math.round(steps) + 1;
        if (index < 1 || index > biomes.size() || Math.abs(weirdness - marker(index)) > MARKER_HALF_WIDTH) {
            return 0;
        }
        return index;
    }

    public int layerAt(int y) {
        return y >= deepBelowY ? UPPER : y >= bottomBelowY ? DEEP : BOTTOM;
    }

    public int code(double u, boolean volcano, Supplier<ResourceKey<Biome>> surface, Supplier<ResourceKey<Biome>[]> cell) {
        if (volcano) {
            return pack(volcanoStack[UPPER], volcanoStack[DEEP], volcanoStack[BOTTOM]);
        }
        return pack(layers[UPPER].pick(u, surface, cell, perColumn), layers[DEEP].pick(u, surface, cell, perColumn),
                layers[BOTTOM].pick(u, surface, cell, perColumn));
    }

    public int spread() {
        return spread;
    }

    public boolean perColumn(Supplier<ResourceKey<Biome>> surface) {
        return !perColumn.isEmpty() && perColumn.contains(surface.get());
    }

    public boolean wholeClaimed(double u, Supplier<ResourceKey<Biome>[]> cell) {
        for (Layer layer : layers) {
            if (layer.whole(u, cell) != 0) {
                return true;
            }
        }
        return false;
    }

    public int dilate(int code, double u, Supplier<ResourceKey<Biome>[]> cell) {
        int[] types = {unpack(code, UPPER), unpack(code, DEEP), unpack(code, BOTTOM)};
        for (int l = 0; l < 3; l++) {
            int type = layers[l].whole(u, cell);
            if (type != 0) {
                types[l] = type;
            }
        }
        return pack(types[UPPER], types[DEEP], types[BOTTOM]);
    }

    public static int pack(int upper, int deep, int bottom) {
        return upper | deep << 5 | bottom << 10;
    }

    public static int unpack(int code, int layer) {
        return code >> 5 * layer & 31;
    }

    public static synchronized CaveTable get() {
        if (loaded == null) {
            loaded = read();
        }
        return loaded;
    }

    private static CaveTable read() {
        try (InputStream stream = CaveTable.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("Terrains cave table " + RESOURCE + " is missing from the mod jar");
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return parse(JsonParser.parseReader(reader).getAsJsonObject());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the Terrains cave table " + RESOURCE, e);
        }
    }

    public static CaveTable parse(JsonObject json) {
        for (String key : json.keySet()) {
            if (!TOP_KEYS.contains(key)) {
                throw new IllegalStateException("Cave table: unknown entry '" + key + "'");
            }
        }
        int cellSize = json.get("cell_size").getAsInt();
        float cellWarp = json.get("cell_warp").getAsFloat();
        float edgeFade = json.get("edge_fade").getAsFloat();
        float minDepth = json.get("min_depth").getAsFloat();
        int deepBelowY = json.get("deep_below_y").getAsInt();
        int bottomBelowY = json.get("bottom_below_y").getAsInt();
        if (cellSize < 32 || cellWarp < 0 || edgeFade <= 0 || bottomBelowY >= deepBelowY) {
            throw new IllegalStateException("Cave table: cell_size must be 32+, cell_warp 0+, edge_fade above 0 and bottom_below_y below deep_below_y");
        }
        Set<ResourceKey<Biome>> all = new LinkedHashSet<>();
        JsonObject layersJson = json.getAsJsonObject("layers");
        for (String name : LAYER_NAMES) {
            JsonObject layer = layersJson.getAsJsonObject(name);
            if (layer == null) {
                continue;
            }
            for (JsonElement type : arrayOrEmpty(layer, "types")) {
                all.add(biome(type.getAsJsonObject().get("biome").getAsString()));
            }
            for (JsonElement claim : arrayOrEmpty(layer, "below_surface")) {
                all.add(biome(claim.getAsJsonObject().get("biome").getAsString()));
            }
        }
        JsonObject volcanoes = json.has("below_volcanoes") ? json.getAsJsonObject("below_volcanoes") : new JsonObject();
        for (String name : LAYER_NAMES) {
            if (volcanoes.has(name)) {
                all.add(biome(volcanoes.get(name).getAsString()));
            }
        }
        List<ResourceKey<Biome>> biomes = List.copyOf(all);
        if (biomes.size() > MAX_TYPES) {
            throw new IllegalStateException("Cave table: at most " + MAX_TYPES + " cave biomes");
        }
        Layer[] layers = new Layer[3];
        for (int l = 0; l < 3; l++) {
            JsonObject layer = layersJson.getAsJsonObject(LAYER_NAMES[l]);
            layers[l] = layer == null ? new Layer(0, new int[0], new float[0], List.of(), 0, 0) : parseLayer(LAYER_NAMES[l], layer, biomes);
        }
        int[] volcanoStack = new int[3];
        for (int l = 0; l < 3; l++) {
            volcanoStack[l] = volcanoes.has(LAYER_NAMES[l]) ? biomes.indexOf(biome(volcanoes.get(LAYER_NAMES[l]).getAsString())) + 1 : 0;
        }
        CaveShape[] shapes = new CaveShape[biomes.size() + 1];
        Arrays.fill(shapes, CaveShape.VANILLA);
        JsonObject shapesJson = json.has("shapes") ? json.getAsJsonObject("shapes") : new JsonObject();
        for (String id : shapesJson.keySet()) {
            int index = biomes.indexOf(biome(id)) + 1;
            if (index == 0) {
                throw new IllegalStateException("Cave table: shape for " + id + ", which no layer uses");
            }
            shapes[index] = parseShape(id, shapesJson.getAsJsonObject(id));
        }
        Caverns caverns = parseCaverns(json.has("caverns") ? json.getAsJsonObject("caverns") : new JsonObject(), biomes, layers[UPPER], cellSize);
        return new CaveTable(cellSize, cellWarp, edgeFade, minDepth, deepBelowY, bottomBelowY, biomes, layers, volcanoStack, shapes, caverns);
    }

    private static Caverns parseCaverns(JsonObject json, List<ResourceKey<Biome>> biomes, Layer upper, int cellSize) {
        for (String key : json.keySet()) {
            if (!CAVERN_KEYS.contains(key)) {
                throw new IllegalStateException("Cave table caverns: unknown entry '" + key + "'");
            }
        }
        int spacing = json.has("spacing") ? json.get("spacing").getAsInt() : 192;
        float flatness = json.has("sinkhole_flatness_below") ? json.get("sinkhole_flatness_below").getAsFloat() : 0.1f;
        int ground = json.has("sinkhole_ground_above") ? json.get("sinkhole_ground_above").getAsInt() : 72;
        int depth = json.has("sinkhole_depth_below") ? json.get("sinkhole_depth_below").getAsInt() : 96;
        if (spacing < 64 || spacing > 1024 || flatness < 0 || flatness > 1 || depth < 8) {
            throw new IllegalStateException("Cave table caverns: spacing must be 64 to 1024, sinkhole_flatness_below 0 to 1 and sinkhole_depth_below 8+");
        }
        Set<Integer> upperTypes = new LinkedHashSet<>();
        for (int type : upper.types()) {
            upperTypes.add(type);
        }
        for (Claim claim : upper.claims()) {
            upperTypes.add(claim.type());
        }
        Cavern[] byIndex = new Cavern[biomes.size() + 1];
        int widest = 0;
        Set<Integer> grids = new TreeSet<>();
        JsonObject types = json.has("biomes") ? json.getAsJsonObject("biomes") : new JsonObject();
        for (String id : types.keySet()) {
            int index = biomes.indexOf(biome(id)) + 1;
            if (index == 0 || !upperTypes.contains(index)) {
                throw new IllegalStateException("Cave table caverns: " + id + " is not a cave biome of the upper layer");
            }
            JsonObject type = types.getAsJsonObject(id);
            for (String key : type.keySet()) {
                if (!CAVERN_TYPE_KEYS.contains(key)) {
                    throw new IllegalStateException("Cave table caverns '" + id + "': unknown entry '" + key + "'");
                }
            }
            float chance = type.has("chance") ? type.get("chance").getAsFloat() : 1.0f;
            float sinkholes = type.has("sinkholes") ? type.get("sinkholes").getAsFloat() : 0.0f;
            int grid = type.has("spacing") ? type.get("spacing").getAsInt() : spacing;
            if (grid < 64 || grid > 1024) {
                throw new IllegalStateException("Cave table caverns '" + id + "': spacing must be 64 to 1024");
            }
            int[] width = range(id, type, "width", 16, grid);
            int[] height = range(id, type, "height", 8, 128);
            int smallest = type.has("shrink_to") ? type.get("shrink_to").getAsInt() : width[0];
            int[] floor = type.has("floor") ? range(id, type, "floor", -64, 256) : new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE};
            int[] pillars = type.has("pillars") ? range(id, type, "pillars", 0, 32) : new int[]{0, 0};
            int[] ledges = type.has("ledges") ? range(id, type, "ledges", 0, 32) : new int[]{0, 0};
            int[] waterfalls = type.has("waterfalls") ? range(id, type, "waterfalls", 0, 32) : new int[]{0, 0};
            boolean dry = type.has("dry") && type.get("dry").getAsBoolean();
            boolean perCell = false;
            for (Claim claim : upper.claims()) {
                if (claim.wholeCell() && claim.type() == index) {
                    perCell = true;
                }
            }
            float[] lake = type.has("lake") ? shares(id, type, "lake") : new float[]{0, 0};
            boolean wells = type.has("wells") && type.get("wells").getAsBoolean();
            boolean locate = type.has("locate") && type.get("locate").getAsBoolean();
            int[] giants = type.has("giant_mushrooms") ? range(id, type, "giant_mushrooms", 0, 16) : new int[]{0, 0};
            int[] trees = type.has("mushroom_trees") ? range(id, type, "mushroom_trees", 0, 32) : new int[]{0, 0};
            if (lake[1] > 0 && (!dry || perCell)) {
                throw new IllegalStateException("Cave table caverns '" + id + "': a lake needs a dry cavern biome that is not claimed by whole cells");
            }
            if (wells && lake[1] <= 0) {
                throw new IllegalStateException("Cave table caverns '" + id + "': wells need a lake");
            }
            List<ResourceKey<Biome>> into = new ArrayList<>();
            int[] own = {index};
            if (type.has("into")) {
                for (JsonElement element : type.getAsJsonArray("into")) {
                    ResourceKey<Biome> other = biome(element.getAsString());
                    int at = biomes.indexOf(other) + 1;
                    if (at == 0 || at == index || !upperTypes.contains(at)) {
                        throw new IllegalStateException("Cave table caverns '" + id + "': into must list other cave biomes of the upper layer, not " + element);
                    }
                    into.add(other);
                    own = Arrays.copyOf(own, own.length + 1);
                    own[own.length - 1] = at;
                }
                if (lake[1] <= 0) {
                    throw new IllegalStateException("Cave table caverns '" + id + "': into needs a lake");
                }
            }
            if (perCell && grid != cellSize) {
                throw new IllegalStateException("Cave table caverns '" + id + "': a biome claimed by whole cells has one cavern site per cell, so its spacing must be cell_size");
            }
            if (chance < 0 || chance > 1 || sinkholes < 0 || sinkholes > 1) {
                throw new IllegalStateException("Cave table caverns '" + id + "': chance and sinkholes must be between 0 and 1");
            }
            if (smallest < 16 || smallest > width[0]) {
                throw new IllegalStateException("Cave table caverns '" + id + "': shrink_to must lie between 16 and the smallest width");
            }
            byIndex[index] = new Cavern(biome(id), chance, width[0], width[1], smallest, height[0], height[1], sinkholes, grid, floor[0], floor[1],
                    pillars, ledges, waterfalls, dry, perCell, lake[0], lake[1], wells, own, List.copyOf(into), locate, giants, trees);
            widest = Math.max(widest, width[1]);
            grids.add(grid);
        }
        return new Caverns(spacing, flatness, ground, depth, byIndex, widest, grids.stream().mapToInt(Integer::intValue).toArray());
    }

    private static float[] shares(String id, JsonObject json, String key) {
        JsonArray array = json.getAsJsonArray(key);
        if (array == null || array.size() != 2) {
            throw new IllegalStateException("Cave table caverns '" + id + "': " + key + " must be [smallest, largest]");
        }
        float low = array.get(0).getAsFloat();
        float high = array.get(1).getAsFloat();
        if (!(low > 0) || high > 0.45f || low > high) {
            throw new IllegalStateException("Cave table caverns '" + id + "': " + key + " must lie above 0 and at most 0.45");
        }
        return new float[]{low, high};
    }

    private static int[] range(String id, JsonObject json, String key, int min, int max) {
        JsonArray array = json.getAsJsonArray(key);
        if (array == null || array.size() != 2) {
            throw new IllegalStateException("Cave table caverns '" + id + "': " + key + " must be [smallest, largest]");
        }
        int low = array.get(0).getAsInt();
        int high = array.get(1).getAsInt();
        if (low < min || high > max || low > high) {
            throw new IllegalStateException("Cave table caverns '" + id + "': " + key + " must lie between " + min + " and " + max);
        }
        return new int[]{low, high};
    }

    private static Layer parseLayer(String name, JsonObject json, List<ResourceKey<Biome>> biomes) {
        for (String key : json.keySet()) {
            if (!LAYER_KEYS.contains(key)) {
                throw new IllegalStateException("Cave table layer '" + name + "': unknown entry '" + key + "'");
            }
        }
        float cells = json.get("cells").getAsFloat();
        if (cells < 0 || cells > 1) {
            throw new IllegalStateException("Cave table layer '" + name + "': cells must be between 0 and 1");
        }
        JsonArray typesJson = arrayOrEmpty(json, "types");
        int[] types = new int[typesJson.size()];
        float[] weights = new float[typesJson.size()];
        float total = 0;
        for (int i = 0; i < types.length; i++) {
            JsonObject type = typesJson.get(i).getAsJsonObject();
            types[i] = biomes.indexOf(biome(type.get("biome").getAsString())) + 1;
            weights[i] = type.get("weight").getAsFloat();
            if (weights[i] <= 0) {
                throw new IllegalStateException("Cave table layer '" + name + "': weights must be above 0");
            }
            total += weights[i];
        }
        float[] upTo = new float[types.length];
        float sum = 0;
        for (int i = 0; i < types.length; i++) {
            sum += weights[i];
            upTo[i] = sum / total;
        }
        List<Claim> claims = new ArrayList<>();
        float claimReach = 0;
        float wholeReach = 0;
        for (JsonElement element : arrayOrEmpty(json, "below_surface")) {
            JsonObject claim = element.getAsJsonObject();
            for (String key : claim.keySet()) {
                if (!CLAIM_KEYS.contains(key)) {
                    throw new IllegalStateException("Cave table layer '" + name + "': unknown below_surface entry '" + key + "'");
                }
            }
            float claimCells = claim.has("cells") ? claim.get("cells").getAsFloat() : cells;
            if (claimCells < 0 || claimCells > 1) {
                throw new IllegalStateException("Cave table layer '" + name + "': below_surface cells must be between 0 and 1");
            }
            boolean wholeCell = claim.has("whole_cell") && claim.get("whole_cell").getAsBoolean();
            int spread = claim.has("spread") ? claim.get("spread").getAsInt() : 0;
            if (spread < 0 || spread > 128 || spread > 0 && !wholeCell) {
                throw new IllegalStateException("Cave table layer '" + name + "': below_surface spread must be 0 to 128 and needs whole_cell");
            }
            if (wholeCell) {
                wholeReach = Math.max(wholeReach, claimCells);
            } else {
                claimReach = Math.max(claimReach, claimCells);
            }
            Set<ResourceKey<Biome>> surfaces = new LinkedHashSet<>();
            for (JsonElement surface : claim.getAsJsonArray("surface")) {
                surfaces.add(biome(surface.getAsString()));
            }
            claims.add(new Claim(biomes.indexOf(biome(claim.get("biome").getAsString())) + 1, Set.copyOf(surfaces), claimCells, wholeCell, spread));
        }
        return new Layer(cells, types, upTo, List.copyOf(claims), claimReach, wholeReach);
    }

    private static CaveShape parseShape(String id, JsonObject json) {
        for (String key : json.keySet()) {
            if (!SHAPE_KEYS.contains(key)) {
                throw new IllegalStateException("Cave table shape '" + id + "': unknown entry '" + key + "'");
            }
        }
        CaveShape v = CaveShape.VANILLA;
        float roomChance = number(id, json, "room_chance", v.roomChance(), 0, 1);
        float roomSize = number(id, json, "room_size", v.roomSize(), 0.25f, 4);
        float roomHeight = number(id, json, "room_height", v.roomHeight(), 0.1f, 4);
        float tunnels = number(id, json, "tunnels", v.tunnels(), 0, 8);
        float length = number(id, json, "length", v.length(), 0.1f, 1);
        float width = number(id, json, "width", v.width(), 0.25f, 4);
        float height = number(id, json, "height", v.height(), 0.25f, 4);
        float wiggle = number(id, json, "wiggle", v.wiggle(), 0, 10);
        float pitch = number(id, json, "pitch", v.pitch(), 0, 4);
        float floor = json.has("floor") ? number(id, json, "floor", 0, -1, 1) : v.floor();
        float roof = number(id, json, "roof", v.roof(), -1, 1);
        int lavaDepth = json.has("lava_depth") ? (int) number(id, json, "lava_depth", 0, -64, 128) : v.lavaDepth();
        float fissures = number(id, json, "fissures", v.fissures(), 0, 4);
        if (!Float.isNaN(floor) && floor >= roof) {
            throw new IllegalStateException("Cave table shape '" + id + "': floor must be below roof");
        }
        return new CaveShape(roomChance, roomSize, roomHeight, tunnels, length, width, height, wiggle, pitch, floor, roof, lavaDepth, fissures);
    }

    private static float number(String id, JsonObject json, String key, float fallback, float min, float max) {
        if (!json.has(key)) {
            return fallback;
        }
        float value = json.get(key).getAsFloat();
        if (!(value >= min && value <= max)) {
            throw new IllegalStateException("Cave table shape '" + id + "': " + key + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static JsonArray arrayOrEmpty(JsonObject json, String key) {
        return json.has(key) ? json.getAsJsonArray(key) : new JsonArray();
    }

    private static ResourceKey<Biome> biome(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            throw new IllegalStateException("Cave table: '" + id + "' is not a biome id");
        }
        return ResourceKey.create(Registries.BIOME, location);
    }
}
