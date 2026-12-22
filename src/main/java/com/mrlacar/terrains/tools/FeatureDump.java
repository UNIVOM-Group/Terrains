package com.mrlacar.terrains.tools;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class FeatureDump {
    private static final List<String> CONFIGURED = List.of("cherry_bees_005", "mangrove", "tall_mangrove", "azalea_tree", "huge_red_mushroom",
            "huge_brown_mushroom", "cave_vine", "moss_patch", "moss_vegetation", "moss_patch_ceiling", "dripleaf", "clay_pool_with_dripleaves",
            "clay_with_dripleaves", "lush_caves_clay", "rooted_azalea_tree", "vines", "patch_sugar_cane", "sugar_cane", "mushroom_island_vegetation",
            "patch_brown_mushroom", "patch_red_mushroom", "jungle_tree", "mangrove_vegetation", "spore_blossom");
    private static final List<String> PLACED = List.of("cave_vines", "lush_caves_ceiling_vegetation", "lush_caves_clay", "lush_caves_vegetation",
            "rooted_azalea_tree", "classic_vines_cave_feature", "trees_mangrove", "brown_mushroom_normal", "red_mushroom_normal",
            "mushroom_island_vegetation", "glow_lichen", "vines", "patch_sugar_cane", "spore_blossom", "trees_cherry", "disk_sand");
    private static final List<String> BIOMES = List.of("lush_caves", "mangrove_swamp", "mushroom_fields", "cherry_grove", "jungle");

    private FeatureDump() {
    }

    static String run(RegistryAccess access, Path folder) throws IOException {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, access);
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        StringBuilder report = new StringBuilder("Vanilla worldgen entries encoded with their codecs\n");
        dump(report, folder.resolve("configured_feature"), access.registryOrThrow(Registries.CONFIGURED_FEATURE), ConfiguredFeature.DIRECT_CODEC, ops, gson,
                CONFIGURED);
        dump(report, folder.resolve("placed_feature"), access.registryOrThrow(Registries.PLACED_FEATURE), PlacedFeature.DIRECT_CODEC, ops, gson, PLACED);
        dump(report, folder.resolve("biome"), access.registryOrThrow(Registries.BIOME), Biome.DIRECT_CODEC, ops, gson, BIOMES);
        return report.toString();
    }

    private static <T> void dump(StringBuilder report, Path folder, Registry<T> registry, Codec<T> codec, RegistryOps<JsonElement> ops, Gson gson,
                                 List<String> ids) throws IOException {
        Files.createDirectories(folder);
        for (String id : ids) {
            T value = registry.get(ResourceLocation.withDefaultNamespace(id));
            if (value == null) {
                report.append("missing ").append(folder.getFileName()).append(' ').append(id).append('\n');
                continue;
            }
            JsonElement json = codec.encodeStart(ops, value).getOrThrow(false, error -> report.append(id).append(": ").append(error).append('\n'));
            Files.writeString(folder.resolve(id + ".json"), gson.toJson(json), StandardCharsets.UTF_8);
            report.append("wrote ").append(folder.getFileName()).append('/').append(id).append(".json\n");
        }
    }
}
