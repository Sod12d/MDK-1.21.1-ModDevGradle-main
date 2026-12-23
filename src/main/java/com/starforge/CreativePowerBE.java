package com.starforge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

/** TESTING block: pushes unlimited FE into every neighbouring block that accepts energy. */
public class CreativePowerBE extends BlockEntity {
    /** Also exposed as an infinite source so cables from other mods can pull from it. */
    public static final IEnergyStorage INFINITE = new IEnergyStorage() {
        @Override public int receiveEnergy(int max, boolean sim) { return 0; }
        @Override public int extractEnergy(int max, boolean sim) { return max; }
        @Override public int getEnergyStored() { return Integer.MAX_VALUE; }
        @Override public int getMaxEnergyStored() { return Integer.MAX_VALUE; }
        @Override public boolean canExtract() { return true; }
        @Override public boolean canReceive() { return false; }
    };

    public CreativePowerBE(BlockPos pos, BlockState state) {
        super(StarForge.CREATIVE_POWER_BE.get(), pos, state);
    }

    public void tick() {
        for (Direction d : Direction.values()) {
            IEnergyStorage target = level.getCapability(Capabilities.EnergyStorage.BLOCK,
                    worldPosition.relative(d), d.getOpposite());
            if (target != null && target.canReceive()) target.receiveEnergy(Integer.MAX_VALUE, false);
        }
    }
}
