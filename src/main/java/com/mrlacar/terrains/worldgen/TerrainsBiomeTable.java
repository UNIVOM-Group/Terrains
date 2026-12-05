package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The biome table of the Terrains Default overworld, read from {@value #RESOURCE} in the mod jar. The file explains
 * its own format; {@link TerrainsBiomeBuilder} turns it into the biome source's parameter list.
 */
public final class TerrainsBiomeTable {
    public static final String RESOURCE = "/data/terrains/biome_table/overworld.json";

    /** Roles with one biome per humidity column; each may have {@code _variant} and {@code _rare} replacements. */
    public static final List<String> ROLES = List.of("flat", "hill", "foothill", "plateau", "high_plateau", "slope", "peak",
            "beach", "riverside", "estuary");
    /** Where a missing role takes its biomes from (riverside and estuary fall back per cell, when building). */
    private static final Map<String, String> FALLBACK = Map.of("hill", "flat", "foothill", "hill", "plateau", "hill",
            "high_plateau", "plateau", "slope", "plateau", "peak", "slope");
    /** Roles whose cells may be null: the builder uses another role's biome there. */
    private static final Set<String> OPTIONAL_CELLS = Set.of("riverside", "estuary");
    private static final Set<String> ROW_KEYS = Set.of("name", "temperature", "shore", "river", "ocean", "deep_ocean");
    private static final Set<String> TOP_KEYS = Set.of("about", "humidity", "deep_dark_erosion_below", "rows");

    private static TerrainsBiomeTable loaded;

    private final float[] humidity;
    private final float deepDarkErosionBelow;
    private final List<Row> rows;

    private TerrainsBiomeTable(float[] humidity, float deepDarkErosionBelow, List<Row> rows) {
        this.humidity = humidity;
        this.deepDarkErosionBelow = deepDarkErosionBelow;
        this.rows = rows;
    }

    /** The same table with another erosion limit for the deep dark; the metrics use it to try limits. */
    public TerrainsBiomeTable withDeepDarkErosionBelow(float limit) {
        return new TerrainsBiomeTable(humidity, limit, rows);
    }

    /** One biome per humidity column, with optional replacements. */
    public record Cell(ResourceKey<Biome> base, ResourceKey<Biome> variant, ResourceKey<Biome> rare) {
    }

    /** One temperature band. */
    public record Row(String name, float temperatureMin, float temperatureMax, Map<String, Cell[]> roles,
                      ResourceKey<Biome> shore, ResourceKey<Biome> river, ResourceKey<Biome> ocean, ResourceKey<Biome> deepOcean) {
        public Cell cell(String role, int humidity) {
            return roles.get(role)[humidity];
        }
    }

    /** Humidity band edges, from -1 to 1. */
    public float[] humidity() {
        return humidity.clone();
    }

    public int humidityBands() {
        return humidity.length - 1;
    }

    /** Erosion below which the deep dark grows at the bottom of the world (vanilla: -0.375). */
    public float deepDarkErosionBelow() {
        return deepDarkErosionBelow;
    }

    public List<Row> rows() {
        return rows;
    }

    /** Every biome the table names. */
    public Set<ResourceKey<Biome>> biomes() {
        Set<ResourceKey<Biome>> biomes = new LinkedHashSet<>();
        for (Row row : rows) {
            for (Cell[] cells : row.roles().values()) {
                for (Cell cell : cells) {
                    for (ResourceKey<Biome> biome : new ResourceKey[]{cell.base(), cell.variant(), cell.rare()}) {
                        if (biome != null) {
                            biomes.add(biome);
                        }
                    }
                }
            }
            biomes.add(row.shore());
            biomes.add(row.river());
            biomes.add(row.ocean());
            biomes.add(row.deepOcean());
        }
        return biomes;
    }

    /** The table shipped in the mod jar, read once. */
    public static synchronized TerrainsBiomeTable get() {
        if (loaded == null) {
            loaded = read();
        }
        return loaded;
    }

    private static TerrainsBiomeTable read() {
        try (InputStream stream = TerrainsBiomeTable.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("Terrains biome table " + RESOURCE + " is missing from the mod jar");
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return parse(JsonParser.parseReader(reader).getAsJsonObject());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the Terrains biome table " + RESOURCE, e);
        }
    }

    /** Reads and checks a table; errors name the row and role at fault. */
    public static TerrainsBiomeTable parse(JsonObject json) {
        for (String key : json.keySet()) {
            if (!TOP_KEYS.contains(key)) {
                throw new IllegalStateException("Biome table: unknown entry '" + key + "'");
            }
        }
        float[] humidity = floats(json.getAsJsonArray("humidity"), "humidity");
        checkEdges(humidity, "humidity");
        float deepDark = json.get("deep_dark_erosion_below").getAsFloat();
        List<Row> rows = new ArrayList<>();
        float expectedMin = -1.0f;
        for (JsonElement element : json.getAsJsonArray("rows")) {
            Row row = parseRow(element.getAsJsonObject(), humidity.length - 1);
            if (row.temperatureMin() != expectedMin || !(row.temperatureMax() > row.temperatureMin())) {
                throw new IllegalStateException("Biome table row '" + row.name() + "': temperature bands must follow each other from -1 to 1");
            }
            expectedMin = row.temperatureMax();
            rows.add(row);
        }
        if (expectedMin != 1.0f) {
            throw new IllegalStateException("Biome table: the last row must reach temperature 1");
        }
        return new TerrainsBiomeTable(humidity, deepDark, List.copyOf(rows));
    }

    private static Row parseRow(JsonObject json, int columns) {
        String name = json.get("name").getAsString();
        float[] temperature = floats(json.getAsJsonArray("temperature"), name + " temperature");
        if (temperature.length != 2) {
            throw new IllegalStateException("Biome table row '" + name + "': temperature must be [from, to]");
        }
        for (String key : json.keySet()) {
            String role = key.endsWith("_variant") ? key.substring(0, key.length() - "_variant".length())
                    : key.endsWith("_rare") ? key.substring(0, key.length() - "_rare".length()) : key;
            if (!ROW_KEYS.contains(key) && !ROLES.contains(role)) {
                throw new IllegalStateException("Biome table row '" + name + "': unknown entry '" + key + "'");
            }
        }
        Map<String, Cell[]> roles = new LinkedHashMap<>();
        for (String role : ROLES) {
            roles.put(role, cells(json, name, role, columns, roles));
        }
        return new Row(name, temperature[0], temperature[1], Map.copyOf(roles), biome(json, name, "shore"), biome(json, name, "river"), biome(json, name, "ocean"),
                biome(json, name, "deep_ocean"));
    }

    private static Cell[] cells(JsonObject json, String row, String role, int columns, Map<String, Cell[]> resolved) {
        if (!json.has(role)) {
            if (json.has(role + "_variant") || json.has(role + "_rare")) {
                throw new IllegalStateException("Biome table row '" + row + "': '" + role + "_variant' or '_rare' without '" + role + "'");
            }
            String fallback = FALLBACK.get(role);
            if (fallback != null) {
                return resolved.get(fallback);
            }
            if (OPTIONAL_CELLS.contains(role)) {
                return new Cell[columns];
            }
            throw new IllegalStateException("Biome table row '" + row + "': '" + role + "' is missing");
        }
        ResourceKey<Biome>[] base = column(json.get(role), row, role, columns);
        ResourceKey<Biome>[] variant = json.has(role + "_variant") ? column(json.get(role + "_variant"), row, role + "_variant", columns) : null;
        ResourceKey<Biome>[] rare = json.has(role + "_rare") ? column(json.get(role + "_rare"), row, role + "_rare", columns) : null;
        Cell[] cells = new Cell[columns];
        for (int j = 0; j < columns; j++) {
            if (base[j] == null) {
                if (!OPTIONAL_CELLS.contains(role)) {
                    throw new IllegalStateException("Biome table row '" + row + "': '" + role + "' has no biome in humidity column " + (j + 1));
                }
                continue;
            }
            cells[j] = new Cell(base[j], variant == null ? null : variant[j], rare == null ? null : rare[j]);
        }
        return cells;
    }

    @SuppressWarnings("unchecked")
    private static ResourceKey<Biome>[] column(JsonElement json, String row, String role, int columns) {
        ResourceKey<Biome>[] keys = new ResourceKey[columns];
        if (json.isJsonPrimitive()) {
            ResourceKey<Biome> key = key(json.getAsString(), row, role);
            for (int j = 0; j < columns; j++) {
                keys[j] = key;
            }
            return keys;
        }
        JsonArray array = json.getAsJsonArray();
        if (array.size() != columns) {
            throw new IllegalStateException("Biome table row '" + row + "': '" + role + "' needs " + columns + " entries, one per humidity band");
        }
        for (int j = 0; j < columns; j++) {
            keys[j] = array.get(j).isJsonNull() ? null : key(array.get(j).getAsString(), row, role);
        }
        return keys;
    }

    private static ResourceKey<Biome> biome(JsonObject json, String row, String field) {
        if (!json.has(field)) {
            throw new IllegalStateException("Biome table row '" + row + "': '" + field + "' is missing");
        }
        return key(json.get(field).getAsString(), row, field);
    }

    private static ResourceKey<Biome> key(String id, String row, String role) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            throw new IllegalStateException("Biome table row '" + row + "', '" + role + "': '" + id + "' is not a valid biome id");
        }
        return ResourceKey.create(Registries.BIOME, location);
    }

    private static float[] floats(JsonArray array, String what) {
        float[] values = new float[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = array.get(i).getAsFloat();
        }
        return values;
    }

    private static void checkEdges(float[] edges, String what) {
        if (edges.length < 2 || edges[0] != -1.0f || edges[edges.length - 1] != 1.0f) {
            throw new IllegalStateException("Biome table: '" + what + "' must run from -1 to 1");
        }
        for (int i = 1; i < edges.length; i++) {
            if (!(edges[i] > edges[i - 1])) {
                throw new IllegalStateException("Biome table: '" + what + "' must increase");
            }
        }
    }
}
