package com.dmaryanskiy.vanillareforged.grove;

import com.dmaryanskiy.vanillareforged.VanillaReforged;

import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

public final class GrovePlants {
	public static final TagKey<Block> SOIL = TagKey.create(Registries.BLOCK, VanillaReforged.id("ancient_grove_soil"));

	private GrovePlants() {
	}

	public static boolean ancient(BlockState state) {
		return state.is(Blocks.TORCHFLOWER) || state.is(Blocks.TORCHFLOWER_CROP)
				|| state.is(Blocks.PITCHER_PLANT) || state.is(Blocks.PITCHER_CROP);
	}

	public static boolean upper(BlockState state) {
		return state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
				&& state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
	}

	public static String species(BlockState state) {
		if (upper(state)) {
			return null;
		}
		if (state.is(Blocks.TORCHFLOWER) || state.is(Blocks.TORCHFLOWER_CROP)) {
			return "torchflower";
		}
		return state.is(Blocks.PITCHER_PLANT) || state.is(Blocks.PITCHER_CROP) ? "pitcher" : null;
	}
}
