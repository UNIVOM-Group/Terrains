package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

import javax.annotation.Nullable;
import java.util.List;

public record CavernGardenConfiguration(List<Tree> trees, List<Tree> wetTrees) implements FeatureConfiguration {
    public static final Codec<CavernGardenConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Tree.CODEC.listOf().fieldOf("trees").forGetter(CavernGardenConfiguration::trees),
            Tree.CODEC.listOf().fieldOf("wet_trees").forGetter(CavernGardenConfiguration::wetTrees)
    ).apply(instance, CavernGardenConfiguration::new));

    public record Tree(Holder<ConfiguredFeature<?, ?>> feature, int weight) {
        public static final Codec<Tree> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ConfiguredFeature.CODEC.fieldOf("feature").forGetter(Tree::feature),
                Codec.intRange(1, 1000).fieldOf("weight").forGetter(Tree::weight)
        ).apply(instance, Tree::new));
    }

    @Nullable
    public static Holder<ConfiguredFeature<?, ?>> pick(List<Tree> trees, double unit) {
        int total = 0;
        for (Tree tree : trees) {
            total += tree.weight();
        }
        if (total == 0) {
            return null;
        }
        double left = unit * total;
        for (Tree tree : trees) {
            left -= tree.weight();
            if (left < 0) {
                return tree.feature();
            }
        }
        return trees.get(trees.size() - 1).feature();
    }
}
