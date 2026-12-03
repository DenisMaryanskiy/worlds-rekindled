package com.dmaryanskiy.vanillareforged.grove;

import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class AncientGroves {
	private static final Map<ServerLevel, GroveManager> LEVELS = new IdentityHashMap<>();
	private static GroveSettings settings = GroveSettings.DEFAULT;

	private AncientGroves() {
	}

	public static void initialize() {
		ServerLifecycleEvents.SERVER_STARTING.register(server -> settings = GroveSettings.load());
		ServerLevelEvents.LOAD.register((server, level) -> {
			if (level.dimension().equals(Level.OVERWORLD)) {
				get(level);
			}
		});
		ServerLevelEvents.UNLOAD.register((server, level) -> LEVELS.remove(level));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> LEVELS.clear());
		ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
			if (level.dimension().equals(Level.OVERWORLD)) {
				get(level).chunkLoaded(chunk);
			}
		});
		ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
			GroveManager manager = LEVELS.get(level);
			if (manager != null) {
				manager.chunkUnloaded(chunk);
			}
		});
		ServerTickEvents.END_LEVEL_TICK.register(level -> {
			GroveManager manager = LEVELS.get(level);
			if (manager != null) {
				manager.tick();
			}
		});
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
				Commands.literal("grove").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(context -> {
					ServerLevel level = context.getSource().getLevel();
					if (!level.dimension().equals(Level.OVERWORLD)) {
						context.getSource().sendFailure(Component.translatable("commands.vanillareforged.grove.overworld"));
						return 0;
					}
					GroveGraph.Snapshot state = get(level).at(BlockPos.containing(context.getSource().getPosition()));
					context.getSource().sendSuccess(() -> Component.translatable("commands.vanillareforged.grove.status",
							state.stage(), String.format(Locale.ROOT, "%.2f", state.score()), state.area()), false);
					return state.stage();
				})));
	}

	public static GroveManager get(ServerLevel level) {
		return LEVELS.computeIfAbsent(level, key -> new GroveManager(key, settings));
	}

	public static void blockChanged(ServerLevel level, BlockPos pos, BlockState before, BlockState after) {
		GroveManager manager = LEVELS.get(level);
		if (manager != null) {
			manager.changed(pos, before, after);
		}
	}
}
