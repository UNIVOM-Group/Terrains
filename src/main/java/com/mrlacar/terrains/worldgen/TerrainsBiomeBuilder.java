package com.mrlacar.terrains.worldgen;

import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the {@link TerrainsBiomeTable} into the biome source's parameter list. It follows vanilla's
 * {@code OverworldBiomeBuilder} cell by cell (same continentalness, erosion and weirdness slices, same
 * underground biomes), with three changes:
 * <ul>
 *   <li>which biome a cell gets comes from the table's roles instead of vanilla's hardcoded pickers;</li>
 *   <li>erosion 0.05 to 1 (vanilla's bands 4 to 6) is all flat land since phase 1, so vanilla's shattered
 *   (band 5) and swamp (band 6) cells are flat-land cells here; swamps and mangroves are placed along rivers
 *   and coasts by the {@code riverside}, {@code estuary} and {@code beach} roles instead;</li>
 *   <li>the deep dark's erosion limit is the table's, since phase 1 changed how erosion spreads.</li>
 * </ul>
 */
public final class TerrainsBiomeBuilder {
    private static final Climate.Parameter FULL_RANGE = Climate.Parameter.span(-1.0F, 1.0F);
    private static final Climate.Parameter MUSHROOM_FIELDS = Climate.Parameter.span(-1.2F, -1.05F);
    private static final Climate.Parameter DEEP_OCEAN = Climate.Parameter.span(-1.05F, -0.455F);
    private static final Climate.Parameter OCEAN = Climate.Parameter.span(-0.455F, -0.19F);
    private static final Climate.Parameter COAST = Climate.Parameter.span(-0.19F, -0.11F);
    private static final Climate.Parameter NEAR_INLAND = Climate.Parameter.span(-0.11F, 0.03F);
    private static final Climate.Parameter MID_INLAND = Climate.Parameter.span(0.03F, 0.3F);
    private static final Climate.Parameter FAR_INLAND = Climate.Parameter.span(0.3F, 1.0F);
    private static final Climate.Parameter[] EROSIONS = {
            Climate.Parameter.span(-1.0F, -0.78F),
            Climate.Parameter.span(-0.78F, -0.375F),
            Climate.Parameter.span(-0.375F, -0.2225F),
            Climate.Parameter.span(-0.2225F, 0.05F),
            Climate.Parameter.span(0.05F, 0.45F),
            Climate.Parameter.span(0.45F, 0.55F),
            Climate.Parameter.span(0.55F, 1.0F)
    };
    /** Flat land since phase 1: vanilla's erosion bands 4 to 6. */
    private static final Climate.Parameter FLAT_EROSION = Climate.Parameter.span(EROSIONS[4], EROSIONS[6]);
    /** {@code _rare} replacements apply in weirdness slices starting at or above this. */
    private static final long RARE_WEIRDNESS = Climate.quantizeCoord(0.4F);

    private enum Slice { VALLEY, LOW, MID, HIGH, PEAK }

    private final TerrainsBiomeTable table;
    private final List<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> entries = new ArrayList<>();

    private TerrainsBiomeBuilder(TerrainsBiomeTable table) {
        this.table = table;
    }

    /** The parameter list of the table, by biome key. */
    public static List<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> build(TerrainsBiomeTable table) {
        TerrainsBiomeBuilder builder = new TerrainsBiomeBuilder(table);
        builder.addOffCoast();
        builder.addInland();
        builder.addUnderground();
        return List.copyOf(builder.entries);
    }

    private void addOffCoast() {
        surface(FULL_RANGE, FULL_RANGE, MUSHROOM_FIELDS, FULL_RANGE, FULL_RANGE, Biomes.MUSHROOM_FIELDS);
        for (TerrainsBiomeTable.Row row : table.rows()) {
            Climate.Parameter temperature = temperature(row);
            surface(temperature, FULL_RANGE, DEEP_OCEAN, FULL_RANGE, FULL_RANGE, row.deepOcean());
            surface(temperature, FULL_RANGE, OCEAN, FULL_RANGE, FULL_RANGE, row.ocean());
        }
    }

    /** Vanilla's weirdness slices, from -1 to 1. */
    private void addInland() {
        slice(Slice.MID, Climate.Parameter.span(-1.0F, -0.93333334F));
        slice(Slice.HIGH, Climate.Parameter.span(-0.93333334F, -0.7666667F));
        slice(Slice.PEAK, Climate.Parameter.span(-0.7666667F, -0.56666666F));
        slice(Slice.HIGH, Climate.Parameter.span(-0.56666666F, -0.4F));
        slice(Slice.MID, Climate.Parameter.span(-0.4F, -0.26666668F));
        slice(Slice.LOW, Climate.Parameter.span(-0.26666668F, -0.05F));
        slice(Slice.VALLEY, Climate.Parameter.span(-0.05F, 0.05F));
        slice(Slice.LOW, Climate.Parameter.span(0.05F, 0.26666668F));
        slice(Slice.MID, Climate.Parameter.span(0.26666668F, 0.4F));
        slice(Slice.HIGH, Climate.Parameter.span(0.4F, 0.56666666F));
        slice(Slice.PEAK, Climate.Parameter.span(0.56666666F, 0.7666667F));
        slice(Slice.HIGH, Climate.Parameter.span(0.7666667F, 0.93333334F));
        slice(Slice.MID, Climate.Parameter.span(0.93333334F, 1.0F));
    }

    private void slice(Slice slice, Climate.Parameter w) {
        for (TerrainsBiomeTable.Row row : table.rows()) {
            Climate.Parameter t = temperature(row);
            if (slice == Slice.LOW || slice == Slice.MID) {
                // Rocky coasts: vanilla's stony shore, by row since it gets snow on high cliffs.
                surface(t, FULL_RANGE, COAST, Climate.Parameter.span(EROSIONS[0], EROSIONS[2]), w, row.shore());
            }
            if (slice == Slice.VALLEY) {
                // Rivers everywhere but in far-inland mountains, as in vanilla (whose swamps in band 6 are riversides here).
                surface(t, FULL_RANGE, Climate.Parameter.span(COAST, NEAR_INLAND), Climate.Parameter.span(EROSIONS[0], EROSIONS[1]), w, row.river());
                surface(t, FULL_RANGE, Climate.Parameter.span(COAST, FAR_INLAND), Climate.Parameter.span(EROSIONS[2], EROSIONS[6]), w, row.river());
            }
            for (int j = 0; j < table.humidityBands(); j++) {
                Cells c = new Cells(row, j, w);
                switch (slice) {
                    case PEAK -> {
                        c.add(Climate.Parameter.span(COAST, FAR_INLAND), EROSIONS[0], "peak");
                        c.add(Climate.Parameter.span(COAST, NEAR_INLAND), EROSIONS[1], "foothill");
                        c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), EROSIONS[1], "peak");
                        c.add(Climate.Parameter.span(COAST, NEAR_INLAND), Climate.Parameter.span(EROSIONS[2], EROSIONS[3]), "flat");
                        c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), EROSIONS[2], "plateau");
                        c.add(MID_INLAND, EROSIONS[3], "hill");
                        c.add(FAR_INLAND, EROSIONS[3], "plateau");
                    }
                    case HIGH -> {
                        c.add(COAST, Climate.Parameter.span(EROSIONS[0], EROSIONS[1]), "flat");
                        c.add(NEAR_INLAND, EROSIONS[0], "slope");
                        c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), EROSIONS[0], "peak");
                        c.add(NEAR_INLAND, EROSIONS[1], "foothill");
                        c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), EROSIONS[1], "slope");
                        c.add(Climate.Parameter.span(COAST, NEAR_INLAND), Climate.Parameter.span(EROSIONS[2], EROSIONS[3]), "flat");
                        c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), EROSIONS[2], "plateau");
                        c.add(MID_INLAND, EROSIONS[3], "hill");
                        c.add(FAR_INLAND, EROSIONS[3], "plateau");
                    }
                    case MID -> {
                        c.add(Climate.Parameter.span(NEAR_INLAND, FAR_INLAND), EROSIONS[0], "slope");
                        c.add(Climate.Parameter.span(NEAR_INLAND, MID_INLAND), EROSIONS[1], "foothill");
                        c.add(FAR_INLAND, EROSIONS[1], "high_plateau");
                        c.add(NEAR_INLAND, EROSIONS[2], "flat");
                        c.add(MID_INLAND, EROSIONS[2], "hill");
                        c.add(FAR_INLAND, EROSIONS[2], "plateau");
                        c.add(Climate.Parameter.span(COAST, NEAR_INLAND), EROSIONS[3], "flat");
                        c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), EROSIONS[3], "hill");
                    }
                    case LOW -> {
                        c.add(NEAR_INLAND, Climate.Parameter.span(EROSIONS[0], EROSIONS[1]), "hill");
                        c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), Climate.Parameter.span(EROSIONS[0], EROSIONS[1]), "foothill");
                        c.add(NEAR_INLAND, Climate.Parameter.span(EROSIONS[2], EROSIONS[3]), "flat");
                        c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), Climate.Parameter.span(EROSIONS[2], EROSIONS[3]), "hill");
                        c.add(COAST, EROSIONS[3], "beach");
                    }
                    case VALLEY -> c.add(Climate.Parameter.span(MID_INLAND, FAR_INLAND), Climate.Parameter.span(EROSIONS[0], EROSIONS[1]), "hill");
                }
                if (slice != Slice.VALLEY) {
                    addFlat(slice, c);
                }
            }
        }
    }

    /**
     * Flat land (erosion 0.05 to 1). The low slice lines the rivers: its inland cells are river banks. Coasts get
     * beaches where vanilla has them (low slice, and the mid slice's negative half).
     */
    private void addFlat(Slice slice, Cells c) {
        boolean beach = slice == Slice.LOW || slice == Slice.MID && c.w.max() < 0L;
        c.add(COAST, FLAT_EROSION, beach ? "beach" : "flat");
        if (slice == Slice.LOW) {
            ResourceKey<Biome> flat = c.pick("flat");
            ResourceKey<Biome> riverside = orElse(c.pick("riverside"), flat);
            surface(c.t, c.h, NEAR_INLAND, FLAT_EROSION, c.w, orElse(c.pick("estuary"), riverside));
            surface(c.t, c.h, Climate.Parameter.span(MID_INLAND, FAR_INLAND), FLAT_EROSION, c.w, riverside);
        } else {
            c.add(Climate.Parameter.span(NEAR_INLAND, FAR_INLAND), FLAT_EROSION, "flat");
        }
    }

    private void addUnderground() {
        underground(FULL_RANGE, FULL_RANGE, Climate.Parameter.span(0.8F, 1.0F), FULL_RANGE, FULL_RANGE, Biomes.DRIPSTONE_CAVES);
        underground(FULL_RANGE, Climate.Parameter.span(0.7F, 1.0F), FULL_RANGE, FULL_RANGE, FULL_RANGE, Biomes.LUSH_CAVES);
        entries.add(Pair.of(Climate.parameters(FULL_RANGE, FULL_RANGE, FULL_RANGE, Climate.Parameter.span(-1.0F, table.deepDarkErosionBelow()),
                Climate.Parameter.point(1.1F), FULL_RANGE, 0.0F), Biomes.DEEP_DARK));
    }

    /** One humidity column of one temperature row, in one weirdness slice. */
    private final class Cells {
        final TerrainsBiomeTable.Row row;
        final int column;
        final Climate.Parameter t;
        final Climate.Parameter h;
        final Climate.Parameter w;

        Cells(TerrainsBiomeTable.Row row, int column, Climate.Parameter w) {
            this.row = row;
            this.column = column;
            this.t = temperature(row);
            this.h = Climate.Parameter.span(table.humidity()[column], table.humidity()[column + 1]);
            this.w = w;
        }

        /** The biome of a role here, or null where the role leaves the cell empty (riverside, estuary). */
        ResourceKey<Biome> pick(String role) {
            TerrainsBiomeTable.Cell cell = row.cell(role, column);
            if (cell == null) {
                return null;
            }
            if (cell.rare() != null && w.min() >= RARE_WEIRDNESS) {
                return cell.rare();
            }
            if (cell.variant() != null && w.max() >= 0L) {
                return cell.variant();
            }
            return cell.base();
        }

        void add(Climate.Parameter continentalness, Climate.Parameter erosion, String role) {
            surface(t, h, continentalness, erosion, w, pick(role));
        }
    }

    private static Climate.Parameter temperature(TerrainsBiomeTable.Row row) {
        return Climate.Parameter.span(row.temperatureMin(), row.temperatureMax());
    }

    private static ResourceKey<Biome> orElse(ResourceKey<Biome> biome, ResourceKey<Biome> fallback) {
        return biome != null ? biome : fallback;
    }

    /** Surface biomes are placed at depth 0 and 1, like vanilla's. */
    private void surface(Climate.Parameter temperature, Climate.Parameter humidity, Climate.Parameter continentalness,
                         Climate.Parameter erosion, Climate.Parameter weirdness, ResourceKey<Biome> biome) {
        if (biome == null) {
            throw new IllegalStateException("Terrains biome table left a cell empty");
        }
        entries.add(Pair.of(Climate.parameters(temperature, humidity, continentalness, erosion, Climate.Parameter.point(0.0F), weirdness, 0.0F), biome));
        entries.add(Pair.of(Climate.parameters(temperature, humidity, continentalness, erosion, Climate.Parameter.point(1.0F), weirdness, 0.0F), biome));
    }

    private void underground(Climate.Parameter temperature, Climate.Parameter humidity, Climate.Parameter continentalness,
                             Climate.Parameter erosion, Climate.Parameter weirdness, ResourceKey<Biome> biome) {
        entries.add(Pair.of(Climate.parameters(temperature, humidity, continentalness, erosion, Climate.Parameter.span(0.2F, 0.9F), weirdness, 0.0F), biome));
    }
}
