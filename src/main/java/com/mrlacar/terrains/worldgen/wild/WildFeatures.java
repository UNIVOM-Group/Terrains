package com.mrlacar.terrains.worldgen.wild;

import com.mrlacar.terrains.Terrains;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class WildFeatures {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("wild"));

    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(ForgeRegistries.FEATURES, Terrains.MOD_ID);
    private static final DeferredRegister<PlacementModifierType<?>> PLACEMENTS = DeferredRegister.create(Registries.PLACEMENT_MODIFIER_TYPE, Terrains.MOD_ID);

    public static final RegistryObject<GrassFieldFeature> GRASS_FIELD = FEATURES.register("grass_field", () -> new GrassFieldFeature(GrassFieldFeature.Config.CODEC));
    public static final RegistryObject<GroundPatchFeature> GROUND_PATCH = FEATURES.register("ground_patch", () -> new GroundPatchFeature(GroundPatchFeature.Config.CODEC));
    public static final RegistryObject<FallenLogFeature> FALLEN_LOG = FEATURES.register("fallen_log", () -> new FallenLogFeature(FallenLogFeature.Config.CODEC));
    public static final RegistryObject<RockOutcropFeature> ROCK_OUTCROP = FEATURES.register("rock_outcrop", () -> new RockOutcropFeature(RockOutcropFeature.Config.CODEC));
    public static final RegistryObject<PondFeature> POND = FEATURES.register("pond", () -> new PondFeature(PondFeature.Config.CODEC));
    public static final RegistryObject<CascadeFeature> CASCADE = FEATURES.register("cascade", () -> new CascadeFeature(CascadeFeature.Config.CODEC));
    public static final RegistryObject<KnollFeature> KNOLL = FEATURES.register("knoll", () -> new KnollFeature(KnollFeature.Config.CODEC));
    public static final RegistryObject<RockFormFeature> ROCK_FORM = FEATURES.register("rock_form", () -> new RockFormFeature(RockFormFeature.Config.CODEC));
    public static final RegistryObject<DryWashFeature> DRY_WASH = FEATURES.register("dry_wash", () -> new DryWashFeature(DryWashFeature.Config.CODEC));
    public static final RegistryObject<FumaroleFeature> FUMAROLE = FEATURES.register("fumarole", () -> new FumaroleFeature(FumaroleFeature.Config.CODEC));
    public static final RegistryObject<DeadTreeFeature> DEAD_TREE = FEATURES.register("dead_tree", () -> new DeadTreeFeature(DeadTreeFeature.Config.CODEC));
    public static final RegistryObject<ConiferStandFeature> CONIFER_STAND = FEATURES.register("conifer_stand", () -> new ConiferStandFeature(ConiferStandFeature.Config.CODEC));
    public static final RegistryObject<RockBlobFeature> ROCK_BLOB = FEATURES.register("rock_blob", () -> new RockBlobFeature(BlockStateConfiguration.CODEC));
    public static final RegistryObject<PlacementModifierType<BiomeInFilter>> BIOME_IN = PLACEMENTS.register("biome_in", () -> () -> BiomeInFilter.CODEC);
    public static final RegistryObject<PlacementModifierType<WildPatchFilter>> WILD_PATCH = PLACEMENTS.register("wild_patch", () -> () -> WildPatchFilter.CODEC);

    private WildFeatures() {
    }

    public static void register(IEventBus bus) {
        FEATURES.register(bus);
        PLACEMENTS.register(bus);
    }

    static double noise(NormalNoise noise, double x, double z, double scale, int channel) {
        return noise.getValue(x * 32.0 / scale, channel * 64.0, z * 32.0 / scale);
    }
}
