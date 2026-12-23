package com.starforge;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A Rift Scar: a window onto the other world set into the ground. The cracks in the sky leave scars in the land beneath them, along
 * the same lines. Standing on one hurts and slows you. Once the Rift that made it has closed it turns back into dirt.
 */
public class RiftScarBlock extends Block {
    public RiftScarBlock(Properties props) {
        super(props);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!level.isClientSide && entity instanceof LivingEntity le && !(entity instanceof RiftVisitor) && !(entity instanceof RiftTendril)
                && !le.isSteppingCarefully()) {
            if (le.tickCount % 20 == 0) le.hurt(level.damageSources().magic(), 2.0f);
            le.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0, false, true));
        }
        super.stepOn(level, pos, state, entity);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!RiftNetwork.scarSupported(level, pos)) level.setBlock(pos, Blocks.COARSE_DIRT.defaultBlockState(), 3);
    }

    /** Turns the top block at (x, z) into a scar if it is ordinary soft ground. */
    public static boolean tryPlace(ServerLevel sl, int x, int z) {
        if (!sl.hasChunk(x >> 4, z >> 4)) return false;
        int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState st = sl.getBlockState(pos);
        float hardness = st.getDestroySpeed(sl, pos);
        if (st.isAir() || !st.getFluidState().isEmpty() || st.hasBlockEntity() || hardness < 0f || hardness > 3.5f
                || st.is(StarForge.RIFT_SCAR_BLOCK.get()) || st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES)) return false;
        sl.setBlock(pos, StarForge.RIFT_SCAR_BLOCK.get().defaultBlockState(), 3);
        return true;
    }
}
