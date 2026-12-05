package com.mrlacar.terrains.tools;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mrlacar.terrains.Terrains;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.LongStream;

/**
 * Operator commands for looking at the terrain without flying around:
 * <ul>
 *   <li>{@code /terrains map [radius] [step] [vanilla]}: biome and height map of the area around you, plus a
 *   statistics report, written to {@code <game folder>/terrains/}. With {@code vanilla} it maps the vanilla
 *   Default for this world's seed instead, for before/after comparisons.</li>
 *   <li>{@code /terrains compare [radius] [step]}: compares this world's overworld generator with the vanilla
 *   Default, block by block.</li>
 *   <li>{@code /terrains check}: checks which settings every world preset uses and compares the Terrains
 *   Default with vanilla for this world's seed and a few fixed seeds.</li>
 * </ul>
 * The work runs on background threads; results are reported in chat.
 */
public final class TerrainsCommands {
    private static final int DEFAULT_RADIUS = 2048;
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    private TerrainsCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("terrains")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("map")
                        .executes(context -> map(context.getSource(), DEFAULT_RADIUS, 0, false))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(64, 16384))
                                .executes(context -> map(context.getSource(), radius(context), 0, false))
                                .then(Commands.argument("step", IntegerArgumentType.integer(1, 256))
                                        .executes(context -> map(context.getSource(), radius(context), step(context), false))
                                        .then(Commands.literal("vanilla")
                                                .executes(context -> map(context.getSource(), radius(context), step(context), true))))))
                .then(Commands.literal("compare")
                        .executes(context -> compare(context.getSource(), DEFAULT_RADIUS, 0))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(64, 16384))
                                .executes(context -> compare(context.getSource(), radius(context), 0))
                                .then(Commands.argument("step", IntegerArgumentType.integer(1, 256))
                                        .executes(context -> compare(context.getSource(), radius(context), step(context))))))
                .then(Commands.literal("check")
                        .executes(context -> check(context.getSource()))));
    }

    private static int radius(CommandContext<CommandSourceStack> context) {
        return IntegerArgumentType.getInteger(context, "radius");
    }

    private static int step(CommandContext<CommandSourceStack> context) {
        return IntegerArgumentType.getInteger(context, "step");
    }

    private static int map(CommandSourceStack source, int radius, int requestedStep, boolean vanilla) {
        MinecraftServer server = source.getServer();
        ServerLevel level = source.getLevel();
        int step = requestedStep > 0 ? requestedStep : TerrainMap.autoStep(radius);
        int size = TerrainMap.sizeFor(radius, step);
        if (size > TerrainMap.MAX_SIZE) {
            source.sendFailure(Component.translatable("terrains.command.too_large", size, size, TerrainMap.MAX_SIZE));
            return 0;
        }
        RegistryAccess access = server.registryAccess();
        GeneratorProbe probe;
        try {
            probe = vanilla
                    ? GeneratorProbe.create("vanilla Default (minecraft:overworld)", GeneratorProbe.vanillaDefault(access), access,
                    level.getSeed(), GeneratorProbe.overworldHeights(access))
                    : GeneratorProbe.forLevel(level);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.translatable("terrains.command.not_noise", level.dimension().location().toString()));
            return 0;
        }
        BlockPos center = BlockPos.containing(source.getPosition());
        String name = "map-" + (vanilla ? "vanilla" : level.dimension().location().getPath())
                + "-x" + center.getX() + "-z" + center.getZ() + "-r" + radius + "-s" + step;
        Path folder = ToolOutput.newFolder(server.getServerDirectory().toPath(), name);
        long seed = level.getSeed();
        Component what = Component.translatable(vanilla ? "terrains.command.map.vanilla" : "terrains.command.map.world");
        Component started = Component.translatable("terrains.command.map.start", what, center.getX() + ", " + center.getZ(), size, step);
        return start(source, started, progress -> {
            TerrainMap map = TerrainMap.sample(probe, seed, center.getX(), center.getZ(), radius, step, progress);
            map.write(folder);
            return Component.translatable("terrains.command.map.done", path(folder));
        });
    }

    private static int compare(CommandSourceStack source, int radius, int requestedStep) {
        MinecraftServer server = source.getServer();
        ServerLevel overworld = server.overworld();
        int step = requestedStep > 0 ? requestedStep : Math.max(16, TerrainMap.autoStep(radius) * 4);
        int size = TerrainMap.sizeFor(radius, step);
        if (size > TerrainMap.MAX_SIZE) {
            source.sendFailure(Component.translatable("terrains.command.too_large", size, size, TerrainMap.MAX_SIZE));
            return 0;
        }
        GeneratorProbe world;
        try {
            world = GeneratorProbe.forLevel(overworld);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.translatable("terrains.command.not_noise", overworld.dimension().location().toString()));
            return 0;
        }
        RegistryAccess access = server.registryAccess();
        GeneratorProbe vanilla = GeneratorProbe.create("vanilla Default", GeneratorProbe.vanillaDefault(access), access, overworld.getSeed(), overworld);
        BlockPos center = BlockPos.containing(source.getPosition());
        Component started = Component.translatable("terrains.command.compare.start", String.valueOf(overworld.getSeed()), size, step);
        return start(source, started, progress -> {
            GeneratorComparison.Result result = GeneratorComparison.compare(world, vanilla, center.getX(), center.getZ(), radius, step, progress);
            result.examples().forEach(example -> Terrains.LOGGER.info("[Terrains compare] {}", example));
            return Component.translatable(result.identical() ? "terrains.command.compare.same" : "terrains.command.compare.different", result.summary());
        });
    }

    private static int check(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        long worldSeed = server.overworld().getSeed();
        long[] seeds = LongStream.concat(LongStream.of(worldSeed), Arrays.stream(TerrainsCheck.FIXED_SEEDS)).distinct().toArray();
        Path folder = ToolOutput.newFolder(server.getServerDirectory().toPath(), "check");
        Component started = Component.translatable("terrains.command.check.start", seeds.length);
        return start(source, started, progress -> {
            TerrainsCheck.Result result = TerrainsCheck.run(server.registryAccess(), seeds, false,
                    message -> server.execute(() -> source.sendSuccess(() -> Component.translatable("terrains.command.check.progress", message), false)));
            Files.createDirectories(folder);
            Path report = folder.resolve("check.txt");
            Files.writeString(report, result.report(), StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains check]\n{}", result.report());
            return result.passed()
                    ? Component.translatable("terrains.command.check.pass", path(report))
                    : Component.translatable("terrains.command.check.fail", result.failures(), path(report));
        });
    }

    private static int start(CommandSourceStack source, Component started, Job job) {
        if (!BUSY.compareAndSet(false, true)) {
            source.sendFailure(Component.translatable("terrains.command.busy"));
            return 0;
        }
        source.sendSuccess(() -> started, false);
        MinecraftServer server = source.getServer();
        Thread thread = new Thread(() -> {
            try {
                Component result = job.run(percent -> server.execute(
                        () -> source.sendSuccess(() -> Component.translatable("terrains.command.progress", percent), false)));
                server.execute(() -> source.sendSuccess(() -> result, false));
            } catch (Throwable t) {
                Terrains.LOGGER.error("Terrains tool failed", t);
                server.execute(() -> source.sendFailure(Component.translatable("terrains.command.failed", String.valueOf(t))));
            } finally {
                BUSY.set(false);
            }
        }, "Terrains tool");
        thread.setDaemon(true);
        thread.start();
        return 1;
    }

    private static Component path(Path path) {
        String text = path.toString();
        return Component.literal(text).withStyle(style -> style.withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, text))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable("chat.copy.click"))));
    }

    @FunctionalInterface
    private interface Job {
        Component run(Parallel.Progress progress) throws Exception;
    }
}
