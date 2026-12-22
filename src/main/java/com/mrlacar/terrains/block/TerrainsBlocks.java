package com.mrlacar.terrains.block;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.mixin.FireBlockInvoker;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.properties.WoodType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Supplier;

public final class TerrainsBlocks {
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, Terrains.MOD_ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Terrains.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Terrains.MOD_ID);
    private static final List<RegistryObject<Item>> TAB_ITEMS = new ArrayList<>();
    private static final int BUTTON_TICKS = 30;
    private static final float COMPOST_CHANCE = 0.3f;

    public static final RegistryObject<Block> ALIEN_TURF = block("alien_turf",
            () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_PURPLE).strength(0.6f).sound(SoundType.NYLIUM)));
    public static final RegistryObject<Block> ALIEN_SOIL = block("alien_soil",
            () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_MAGENTA).strength(0.5f).sound(SoundType.ROOTED_DIRT)));
    public static final RegistryObject<Block> IMPACTITE = block("impactite", () -> new Block(rock(MapColor.TERRACOTTA_PURPLE)));
    public static final RegistryObject<Block> GLOWING_IMPACTITE = block("glowing_impactite",
            () -> new Block(rock(MapColor.TERRACOTTA_PURPLE).lightLevel(state -> 8)));
    public static final RegistryObject<Block> STAR_CORE = block("star_core",
            () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.SNOW).strength(1.0f).sound(SoundType.AMETHYST).lightLevel(state -> 15)));
    public static final RegistryObject<Block> VIOLET_CRYSTAL = block("violet_crystal", () -> new Block(crystal(MapColor.COLOR_PURPLE)));
    public static final RegistryObject<Block> TEAL_CRYSTAL = block("teal_crystal", () -> new Block(crystal(MapColor.COLOR_CYAN)));
    public static final RegistryObject<Block> ALIEN_STEM = block("alien_stem", () -> new RotatedPillarBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.TERRACOTTA_BLUE).instrument(NoteBlockInstrument.BASS).strength(2.0f).sound(SoundType.STEM)));
    public static final RegistryObject<Block> ALIEN_CAP = block("alien_cap",
            () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_MAGENTA).strength(1.0f).sound(SoundType.WART_BLOCK)));
    public static final RegistryObject<Block> ALIEN_FOLIAGE = block("alien_foliage",
            () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_CYAN).strength(0.6f).sound(SoundType.MOSS)));
    public static final RegistryObject<Block> GLOW_POD = block("glow_pod",
            () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_GREEN).strength(0.8f).sound(SoundType.SHROOMLIGHT).lightLevel(state -> 12)));
    public static final RegistryObject<Block> ALIEN_TENDRIL = block("alien_tendril", () -> new RotatedPillarBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.TERRACOTTA_PURPLE).instrument(NoteBlockInstrument.BASS).strength(1.5f).sound(SoundType.ROOTS)));
    public static final RegistryObject<Block> SMOKE_VENT = block("smoke_vent",
            () -> new SmokeVentBlock(rock(MapColor.COLOR_BLACK).strength(1.25f, 4.2f).sound(SoundType.BASALT)));
    public static final RegistryObject<Block> GEYSER_VENT = block("geyser_vent",
            () -> new GeyserVentBlock(rock(MapColor.TERRACOTTA_WHITE).strength(1.25f, 4.2f).sound(SoundType.CALCITE)));

    public static final RegistryObject<Block> TRAVERTINE = block("travertine",
            () -> new Block(rock(MapColor.TERRACOTTA_WHITE).strength(0.75f).sound(SoundType.CALCITE)));
    public static final RegistryObject<Block> ORANGE_MICROBIAL_MAT = block("orange_microbial_mat", () -> new Block(mat(MapColor.TERRACOTTA_ORANGE)));
    public static final RegistryObject<Block> YELLOW_MICROBIAL_MAT = block("yellow_microbial_mat", () -> new Block(mat(MapColor.TERRACOTTA_YELLOW)));
    public static final RegistryObject<Block> GREEN_MICROBIAL_MAT = block("green_microbial_mat", () -> new Block(mat(MapColor.TERRACOTTA_LIGHT_GREEN)));
    public static final RegistryObject<Block> BROWN_MICROBIAL_MAT = block("brown_microbial_mat", () -> new Block(mat(MapColor.TERRACOTTA_BROWN)));
    public static final RegistryObject<Block> VOLCANIC_ASH = block("volcanic_ash", () -> new Block(loose(MapColor.COLOR_GRAY).sound(SoundType.SOUL_SAND)));
    public static final RegistryObject<Block> PUMICE = block("pumice", () -> new Block(rock(MapColor.COLOR_LIGHT_GRAY).strength(0.75f, 3.0f)));
    public static final RegistryObject<Block> BLACK_SAND = block("black_sand", () -> new Block(loose(MapColor.COLOR_BLACK).sound(SoundType.SAND)));
    public static final RegistryObject<Block> LAVA_CRUST = block("lava_crust", () -> new Block(rock(MapColor.COLOR_BLACK).strength(1.25f, 4.2f)
            .sound(SoundType.BASALT).lightLevel(state -> 4).emissiveRendering((state, level, pos) -> true)));
    public static final RegistryObject<Block> GLACIAL_ICE = block("glacial_ice", () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.ICE)
            .instrument(NoteBlockInstrument.CHIME).friction(0.98f).strength(0.5f).sound(SoundType.GLASS)));
    public static final RegistryObject<Block> GLACIAL_TILL = block("glacial_till",
            () -> new Block(loose(MapColor.TERRACOTTA_LIGHT_GRAY).strength(0.6f).sound(SoundType.GRAVEL)));
    public static final RegistryObject<Block> LIMESTONE = block("limestone", () -> new Block(rock(MapColor.TERRACOTTA_WHITE).sound(SoundType.STONE)));
    public static final RegistryObject<Block> MOSSY_LIMESTONE = block("mossy_limestone",
            () -> new Block(rock(MapColor.TERRACOTTA_LIGHT_GREEN).sound(SoundType.STONE)));
    public static final RegistryObject<Block> CORAL_SAND = block("coral_sand", () -> new Block(loose(MapColor.QUARTZ).sound(SoundType.SAND)));
    public static final RegistryObject<Block> REEF_ROCK = block("reef_rock",
            () -> new Block(rock(MapColor.TERRACOTTA_WHITE).strength(1.25f, 6.0f).sound(SoundType.DRIPSTONE_BLOCK)));
    public static final RegistryObject<Block> CHARRED_LOG = block("charred_log", () -> new RotatedPillarBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLACK).instrument(NoteBlockInstrument.BASS).strength(2.0f).sound(SoundType.WOOD)));

    public static final RegistryObject<Block> PALM_LOG = block("palm_log", () -> new PalmLogBlock(wood().strength(2.0f)
            .mapColor(state -> state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y ? MapColor.WOOD : MapColor.TERRACOTTA_LIGHT_GRAY)));
    public static final RegistryObject<Block> STRIPPED_PALM_LOG = block("stripped_palm_log", () -> new RotatedPillarBlock(wood().strength(2.0f)));
    public static final RegistryObject<Block> PALM_PLANKS = block("palm_planks", () -> new Block(wood()));
    public static final RegistryObject<Block> PALM_LEAVES = block("palm_leaves", () -> new LeavesBlock(BlockBehaviour.Properties.copy(Blocks.JUNGLE_LEAVES)));
    public static final RegistryObject<Block> PALM_SAPLING = block("palm_sapling",
            () -> new PalmSaplingBlock(BlockBehaviour.Properties.copy(Blocks.JUNGLE_SAPLING)));
    public static final RegistryObject<Block> PALM_STAIRS = block("palm_stairs", () -> new StairBlock(() -> PALM_PLANKS.get().defaultBlockState(), wood()));
    public static final RegistryObject<Block> PALM_SLAB = block("palm_slab", () -> new SlabBlock(wood()));
    public static final RegistryObject<Block> PALM_FENCE = block("palm_fence", () -> new FenceBlock(wood()));
    public static final RegistryObject<Block> PALM_FENCE_GATE = block("palm_fence_gate", () -> new FenceGateBlock(wood().forceSolidOn(), WoodType.JUNGLE));
    public static final RegistryObject<Block> PALM_DOOR = block("palm_door", () -> new DoorBlock(wood().strength(3.0f).noOcclusion()
            .pushReaction(PushReaction.DESTROY), BlockSetType.JUNGLE), DoubleHighBlockItem::new);
    public static final RegistryObject<Block> PALM_TRAPDOOR = block("palm_trapdoor", () -> new TrapDoorBlock(wood().strength(3.0f).noOcclusion()
            .isValidSpawn((state, level, pos, type) -> false), BlockSetType.JUNGLE));
    public static final RegistryObject<Block> PALM_PRESSURE_PLATE = block("palm_pressure_plate", () -> new PressurePlateBlock(
            PressurePlateBlock.Sensitivity.EVERYTHING, wood().forceSolidOn().noCollission().strength(0.5f).pushReaction(PushReaction.DESTROY), BlockSetType.JUNGLE));
    public static final RegistryObject<Block> PALM_BUTTON = block("palm_button", () -> new ButtonBlock(BlockBehaviour.Properties.of().noCollission()
            .strength(0.5f).pushReaction(PushReaction.DESTROY), BlockSetType.JUNGLE, BUTTON_TICKS, true));

    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("terrains", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.terrains"))
            .icon(() -> new ItemStack(IMPACTITE.get()))
            .displayItems((parameters, output) -> TAB_ITEMS.forEach(item -> output.accept(item.get())))
            .build());

    private TerrainsBlocks() {
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TABS.register(bus);
        bus.addListener(TerrainsBlocks::setup);
    }

    private static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            FireBlockInvoker fire = (FireBlockInvoker) Blocks.FIRE;
            for (RegistryObject<Block> log : List.of(PALM_LOG, STRIPPED_PALM_LOG)) {
                fire.terrains$setFlammable(log.get(), 5, 5);
            }
            for (RegistryObject<Block> planks : List.of(PALM_PLANKS, PALM_STAIRS, PALM_SLAB, PALM_FENCE, PALM_FENCE_GATE)) {
                fire.terrains$setFlammable(planks.get(), 5, 20);
            }
            fire.terrains$setFlammable(PALM_LEAVES.get(), 30, 60);
            ComposterBlock.COMPOSTABLES.put(PALM_LEAVES.get().asItem(), COMPOST_CHANCE);
            ComposterBlock.COMPOSTABLES.put(PALM_SAPLING.get().asItem(), COMPOST_CHANCE);
        });
    }

    private static RegistryObject<Block> block(String name, Supplier<Block> factory) {
        return block(name, factory, BlockItem::new);
    }

    private static RegistryObject<Block> block(String name, Supplier<Block> factory, BiFunction<Block, Item.Properties, Item> item) {
        RegistryObject<Block> block = BLOCKS.register(name, factory);
        TAB_ITEMS.add(ITEMS.register(name, () -> item.apply(block.get(), new Item.Properties())));
        return block;
    }

    private static BlockBehaviour.Properties rock(MapColor color) {
        return BlockBehaviour.Properties.of().mapColor(color).instrument(NoteBlockInstrument.BASEDRUM).requiresCorrectToolForDrops().strength(1.5f, 6.0f)
                .sound(SoundType.TUFF);
    }

    private static BlockBehaviour.Properties crystal(MapColor color) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(1.5f).sound(SoundType.AMETHYST).requiresCorrectToolForDrops().lightLevel(state -> 6);
    }

    private static BlockBehaviour.Properties loose(MapColor color) {
        return BlockBehaviour.Properties.of().mapColor(color).instrument(NoteBlockInstrument.SNARE).strength(0.5f);
    }

    private static BlockBehaviour.Properties mat(MapColor color) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(0.5f).sound(SoundType.MUD);
    }

    private static BlockBehaviour.Properties wood() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).instrument(NoteBlockInstrument.BASS).strength(2.0f, 3.0f).sound(SoundType.WOOD).ignitedByLava();
    }
}
