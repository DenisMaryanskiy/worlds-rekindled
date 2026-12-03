package com.dmaryanskiy.vanillareforged.mixin;

import com.dmaryanskiy.vanillareforged.grove.AncientGroves;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** Fabric's player events do not cover growth, explosions or command-driven changes. */
@Mixin(LevelChunk.class)
public abstract class GroveChunkMixin {
	@Shadow @Final private Level level;

	@Inject(method = "setBlockState", at = @At("RETURN"))
	private void groveChanged(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> result) {
		BlockState before = result.getReturnValue();
		if (before != null && level instanceof ServerLevel serverLevel) {
			AncientGroves.blockChanged(serverLevel, pos, before, state);
		}
	}
}
