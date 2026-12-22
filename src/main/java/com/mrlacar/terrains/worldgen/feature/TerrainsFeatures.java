package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.forest.AncientTreeFeature;
import com.mrlacar.terrains.worldgen.forest.GiantLogFeature;
import com.mrlacar.terrains.worldgen.SharedDensity;
import com.mrlacar.terrains.worldgen.caves.CaveColumn;
import com.mrlacar.terrains.worldgen.crater.AlienFungusFeature;
import com.mrlacar.terrains.worldgen.crater.ImpactLogFeature;
import com.mrlacar.terrains.worldgen.crater.ImpactShardFeature;
import com.mrlacar.terrains.worldgen.caves.CaveMarker;
import com.mrlacar.terrains.worldgen.caves.CaveParam;
import com.mrlacar.terrains.worldgen.caves.CaveRockConfiguration;
import com.mrlacar.terrains.worldgen.caves.CaveRockFeature;
import com.mrlacar.terrains.worldgen.caves.CavernGardenConfiguration;
import com.mrlacar.terrains.worldgen.caves.CavernGardenFeature;
import com.mrlacar.terrains.worldgen.caves.CavernWaterFeature;
import com.mrlacar.terrains.worldgen.caves.OasisCavernFeature;
import com.mrlacar.terrains.worldgen.caves.MushroomCavernFeature;
import com.mrlacar.terrains.worldgen.caves.CaveMushroomTreeFeature;
import com.mrlacar.terrains.worldgen.desert.CanyonFeature;
import com.mrlacar.terrains.worldgen.desert.DesertDensity;
import com.mrlacar.terrains.worldgen.desert.PalmTreeFeature;
import com.mrlacar.terrains.worldgen.desert.SpireFeature;
import com.mrlacar.terrains.worldgen.landform.LandformDensity;
import com.mrlacar.terrains.worldgen.landform.LandformFilter;
import com.mrlacar.terrains.worldgen.valley.ValleyFallsFeature;
import com.mrlacar.terrains.worldgen.volcano.HotSpringFeature;
import com.mrlacar.terrains.worldgen.volcano.HighlandFilter;
import com.mrlacar.terrains.worldgen.volcano.SpringFilter;
import com.mrlacar.terrains.worldgen.volcano.VolcanoDensity;
import com.mrlacar.terrains.worldgen.volcano.VolcanoFeature;
import com.mrlacar.terrains.worldgen.wild.WildFeatures;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.SpringConfiguration;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class TerrainsFeatures {
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(ForgeRegistries.FEATURES, Terrains.MOD_ID);
    private static final DeferredRegister<Codec<? extends DensityFunction>> DENSITY_FUNCTION_TYPES =
            DeferredRegister.create(Registries.DENSITY_FUNCTION_TYPE, Terrains.MOD_ID);
    private static final DeferredRegister<TreeDecoratorType<?>> TREE_DECORATOR_TYPES =
            DeferredRegister.create(Registries.TREE_DECORATOR_TYPE, Terrains.MOD_ID);

    private static final DeferredRegister<PlacementModifierType<?>> PLACEMENTS = DeferredRegister.create(Registries.PLACEMENT_MODIFIER_TYPE, Terrains.MOD_ID);

    public static final RegistryObject<StrataFeature> STRATA = FEATURES.register("strata", () -> new StrataFeature(StrataConfiguration.CODEC));
    public static final RegistryObject<CliffSpringFeature> CLIFF_SPRING = FEATURES.register("cliff_spring", () -> new CliffSpringFeature(SpringConfiguration.CODEC));
    public static final RegistryObject<VolcanoFeature> VOLCANO = FEATURES.register("volcano", () -> new VolcanoFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<HotSpringFeature> HOT_SPRINGS = FEATURES.register("hot_springs", () -> new HotSpringFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<CaveRockFeature> CAVE_ROCK = FEATURES.register("cave_rock", () -> new CaveRockFeature(CaveRockConfiguration.CODEC));
    public static final RegistryObject<CavernWaterFeature> CAVERN_WATER = FEATURES.register("cavern_water", () -> new CavernWaterFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<CavernGardenFeature> CAVERN_GARDEN = FEATURES.register("cavern_garden", () -> new CavernGardenFeature(CavernGardenConfiguration.CODEC));
    public static final RegistryObject<OasisCavernFeature> OASIS_CAVERN = FEATURES.register("oasis_cavern", () -> new OasisCavernFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<MushroomCavernFeature> MUSHROOM_CAVERN = FEATURES.register("mushroom_cavern", () -> new MushroomCavernFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<CaveMushroomTreeFeature> CAVE_MUSHROOM_TREE = FEATURES.register("cave_mushroom_tree", () -> new CaveMushroomTreeFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<WallVinesFeature> WALL_VINES = FEATURES.register("wall_vines", () -> new WallVinesFeature(WallVinesConfiguration.CODEC));
    public static final RegistryObject<CliffGardenFeature> CLIFF_GARDEN = FEATURES.register("cliff_garden", () -> new CliffGardenFeature(CliffGardenConfiguration.CODEC));
    public static final RegistryObject<CanyonFeature> DESERT_CANYON = FEATURES.register("desert_canyon", () -> new CanyonFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<SpireFeature> DESERT_SPIRE = FEATURES.register("desert_spire", () -> new SpireFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<PalmTreeFeature> PALM_TREE = FEATURES.register("palm_tree", () -> new PalmTreeFeature(PalmTreeFeature.Config.CODEC));
    public static final RegistryObject<AlienFungusFeature> ALIEN_FUNGUS = FEATURES.register("alien_fungus", () -> new AlienFungusFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<ImpactLogFeature> IMPACT_LOGS = FEATURES.register("impact_logs", () -> new ImpactLogFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<ImpactShardFeature> IMPACT_SHARDS = FEATURES.register("impact_shards", () -> new ImpactShardFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<ValleyFallsFeature> VALLEY_FALLS = FEATURES.register("valley_falls", () -> new ValleyFallsFeature(NoneFeatureConfiguration.CODEC));
    public static final RegistryObject<AncientTreeFeature> ANCIENT_TREE = FEATURES.register("ancient_tree", () -> new AncientTreeFeature(AncientTreeFeature.Config.CODEC));
    public static final RegistryObject<GiantLogFeature> GIANT_LOG = FEATURES.register("giant_log", () -> new GiantLogFeature(GiantLogFeature.Config.CODEC));
    public static final RegistryObject<SeaStackFeature> SEA_STACK = FEATURES.register("sea_stack", () -> new SeaStackFeature(SeaRockConfiguration.CODEC));
    public static final RegistryObject<SeaArchFeature> SEA_ARCH = FEATURES.register("sea_arch", () -> new SeaArchFeature(SeaRockConfiguration.CODEC));
    public static final RegistryObject<Codec<? extends DensityFunction>> VOLCANO_DENSITY = DENSITY_FUNCTION_TYPES.register("volcano", VolcanoDensity.CODEC::codec);
    public static final RegistryObject<Codec<? extends DensityFunction>> DESERT_DENSITY = DENSITY_FUNCTION_TYPES.register("desert", DesertDensity.CODEC::codec);
    public static final RegistryObject<Codec<? extends DensityFunction>> LANDFORM_DENSITY = DENSITY_FUNCTION_TYPES.register("landform", LandformDensity.CODEC::codec);
    public static final RegistryObject<PlacementModifierType<LandformFilter>> LANDFORM_FILTER = PLACEMENTS.register("landform", () -> () -> LandformFilter.CODEC);
    public static final RegistryObject<PlacementModifierType<SpringFilter>> SPRING_FILTER = PLACEMENTS.register("near_spring", () -> () -> SpringFilter.CODEC);
    public static final RegistryObject<PlacementModifierType<HighlandFilter>> HIGHLAND_FILTER = PLACEMENTS.register("volcano_highland", () -> () -> HighlandFilter.CODEC);
    public static final RegistryObject<PlacementModifierType<ClimateFilter>> CLIMATE_FILTER = PLACEMENTS.register("climate", () -> () -> ClimateFilter.CODEC);
    public static final RegistryObject<Codec<? extends DensityFunction>> SHARED_DENSITY = DENSITY_FUNCTION_TYPES.register("shared", SharedDensity.CODEC::codec);
    public static final RegistryObject<Codec<? extends DensityFunction>> CAVE_COLUMN = DENSITY_FUNCTION_TYPES.register("cave_column", CaveColumn.CODEC::codec);
    public static final RegistryObject<Codec<? extends DensityFunction>> CAVE_MARKER = DENSITY_FUNCTION_TYPES.register("cave_marker", CaveMarker.CODEC::codec);
    public static final RegistryObject<Codec<? extends DensityFunction>> CAVE_PARAM = DENSITY_FUNCTION_TYPES.register("cave_param", CaveParam.CODEC::codec);
    public static final RegistryObject<TreeDecoratorType<BeeNestDecorator>> BEE_NEST = TREE_DECORATOR_TYPES.register("bee_nest", () -> new TreeDecoratorType<>(BeeNestDecorator.CODEC));

    private TerrainsFeatures() {
    }

    public static void register(IEventBus bus) {
        FEATURES.register(bus);
        DENSITY_FUNCTION_TYPES.register(bus);
        TREE_DECORATOR_TYPES.register(bus);
        PLACEMENTS.register(bus);
        WildFeatures.register(bus);
    }
}
