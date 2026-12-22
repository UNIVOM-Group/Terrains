package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public record CaveRockConfiguration(List<Rule> rules, Map<ResourceKey<Biome>, List<Rule>> byBiome) implements FeatureConfiguration {
    public static final Codec<CaveRockConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Rule.CODEC.listOf().fieldOf("rules").forGetter(CaveRockConfiguration::rules)
    ).apply(instance, CaveRockConfiguration::of));

    public static CaveRockConfiguration of(List<Rule> rules) {
        Map<ResourceKey<Biome>, List<Rule>> map = new HashMap<>();
        for (Rule rule : rules) {
            map.computeIfAbsent(rule.biome(), key -> new ArrayList<>()).add(rule);
        }
        map.replaceAll((key, list) -> List.copyOf(list));
        return new CaveRockConfiguration(List.copyOf(rules), Map.copyOf(map));
    }

    public record Patch(ResourceKey<NormalNoise.NoiseParameters> noise, float above, float xzScale, float yScale) {
        public static final Codec<Patch> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceKey.codec(Registries.NOISE).fieldOf("noise").forGetter(Patch::noise),
                Codec.FLOAT.fieldOf("above").forGetter(Patch::above),
                Codec.FLOAT.optionalFieldOf("xz_scale", 1.0f).forGetter(Patch::xzScale),
                Codec.FLOAT.optionalFieldOf("y_scale", 1.0f).forGetter(Patch::yScale)
        ).apply(instance, Patch::new));
    }

    public enum Face implements StringRepresentable {
        ANY("any"),
        FLOOR("floor"),
        CEILING("ceiling");

        public static final Codec<Face> CODEC = StringRepresentable.fromEnum(Face::values);

        private final String name;

        Face(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public record Rule(ResourceKey<Biome> biome, RuleTest target, BlockStateProvider state, int skin, Optional<Patch> patch, Face face) {
        public static final Codec<Rule> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceKey.codec(Registries.BIOME).fieldOf("biome").forGetter(Rule::biome),
                RuleTest.CODEC.fieldOf("target").forGetter(Rule::target),
                BlockStateProvider.CODEC.fieldOf("state").forGetter(Rule::state),
                ExtraCodecs.intRange(0, 4).optionalFieldOf("skin", 0).forGetter(Rule::skin),
                Patch.CODEC.optionalFieldOf("patch").forGetter(Rule::patch),
                Face.CODEC.optionalFieldOf("face", Face.ANY).forGetter(Rule::face)
        ).apply(instance, Rule::new));

        public int reach() {
            return face == Face.ANY ? skin : Math.max(skin, 1);
        }
    }
}
