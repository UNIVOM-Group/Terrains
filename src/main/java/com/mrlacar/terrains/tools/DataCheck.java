package com.mrlacar.terrains.tools;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mrlacar.terrains.Terrains;
import net.minecraft.commands.Commands;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;

final class DataCheck {
    private static final int FUNCTION_LEVEL = 2;
    private static final List<String> LANGUAGES = List.of("en_us", "zh_cn");

    private DataCheck() {
    }

    static String run(RegistryAccess.Frozen access, ResourceManager resources) throws IOException, ExecutionException, InterruptedException {
        long start = System.nanoTime();
        ReloadableServerResources server = ReloadableServerResources.loadResources(resources, access, FeatureFlags.DEFAULT_FLAGS, Commands.CommandSelection.DEDICATED,
                FUNCTION_LEVEL, ForkJoinPool.commonPool(), Runnable::run).get();
        LandformChecks checks = new LandformChecks();
        List<Block> blocks = BuiltInRegistries.BLOCK.stream().filter(block -> Terrains.MOD_ID.equals(BuiltInRegistries.BLOCK.getKey(block).getNamespace())).toList();

        List<ResourceLocation> recipes = files(resources, "recipes");
        List<ResourceLocation> lost = recipes.stream().filter(id -> server.getRecipeManager().byKey(id).isEmpty()).toList();
        checks.check(lost.isEmpty() && !recipes.isEmpty(), "recipes loaded: %d of %d %s", recipes.size() - lost.size(), recipes.size(), lost);
        for (ResourceLocation id : recipes) {
            server.getRecipeManager().byKey(id).ifPresent(recipe -> {
                ItemStack result = recipe.getResultItem(access);
                List<String> parts = recipe.getIngredients().stream().filter(part -> !part.isEmpty()).map(DataCheck::first).toList();
                checks.detail("%s: %d x %s from %s", id.getPath(), result.getCount(), BuiltInRegistries.ITEM.getKey(result.getItem()), parts);
            });
        }

        List<ResourceLocation> advancements = files(resources, "advancements");
        checks.check(advancements.stream().allMatch(id -> server.getAdvancements().getAdvancement(id) != null), "advancements loaded: %d", advancements.size());

        List<String> dropless = blocks.stream().filter(block -> server.getLootData().getLootTable(block.getLootTable()) == LootTable.EMPTY).map(DataCheck::name).toList();
        checks.check(dropless.isEmpty(), "every block has a loot table: %d blocks %s", blocks.size(), dropless);

        List<String> bare = blocks.stream().filter(block -> block.asItem() == Items.AIR).map(DataCheck::name).toList();
        checks.check(bare.isEmpty(), "every block has an item %s", bare);

        List<TagKey<Block>> tools = List.of(BlockTags.MINEABLE_WITH_PICKAXE, BlockTags.MINEABLE_WITH_AXE, BlockTags.MINEABLE_WITH_SHOVEL, BlockTags.MINEABLE_WITH_HOE);
        List<String> toolless = blocks.stream().map(Block::defaultBlockState).filter(state -> state.requiresCorrectToolForDrops() && tools.stream().noneMatch(state::is))
                .map(state -> name(state.getBlock())).toList();
        checks.check(toolless.isEmpty(), "blocks that need a tool name one %s", toolless);
        for (Block block : blocks) {
            BlockState state = block.defaultBlockState();
            checks.detail("%s: %s", name(block), String.join(" ", state.getTags().map(tag -> tag.location().toString()).sorted().toList()));
        }

        for (String language : LANGUAGES) {
            JsonObject names = language(language);
            List<String> nameless = blocks.stream().filter(block -> !names.has(block.getDescriptionId())).map(DataCheck::name).toList();
            checks.check(nameless.isEmpty(), "every block has a name in %s %s", language, nameless);
        }

        List<String> textureless = new ArrayList<>();
        for (Block block : blocks) {
            if (DataCheck.class.getResource("/assets/" + Terrains.MOD_ID + "/blockstates/" + name(block) + ".json") == null
                    || DataCheck.class.getResource("/assets/" + Terrains.MOD_ID + "/models/item/" + name(block) + ".json") == null) {
                textureless.add(name(block));
            }
        }
        checks.check(textureless.isEmpty(), "every block has a blockstate file and an item model %s", textureless);
        return checks.report("Terrains data check", start);
    }

    private static List<ResourceLocation> files(ResourceManager resources, String folder) {
        return resources.listResources(folder, id -> id.getNamespace().equals(Terrains.MOD_ID) && id.getPath().endsWith(".json")).keySet().stream()
                .map(id -> Terrains.id(id.getPath().substring(folder.length() + 1, id.getPath().length() - ".json".length()))).sorted().toList();
    }

    private static JsonObject language(String language) throws IOException {
        try (InputStream in = DataCheck.class.getResourceAsStream("/assets/" + Terrains.MOD_ID + "/lang/" + language + ".json")) {
            if (in == null) {
                return new JsonObject();
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static String first(Ingredient part) {
        ItemStack[] items = part.getItems();
        return items.length == 0 ? "nothing" : BuiltInRegistries.ITEM.getKey(items[0].getItem()).getPath() + (items.length > 1 ? " or " + (items.length - 1) + " more" : "");
    }

    private static String name(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).getPath();
    }
}
