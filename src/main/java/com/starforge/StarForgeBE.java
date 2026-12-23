package com.starforge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.ItemStackHandler;

public class StarForgeBE extends BlockEntity implements MenuProvider {
    public static final int FILTER_SLOTS = 9;
    /**
     * GUI data: 0 energy per mille, 1 timer, 2 cycle length, 3 working,
     * 4-21 buffer counts (2 entries each), 22-23 energy, 24-25 capacity, 26-27 cost per cycle,
     * 28 AE2 link status. Big numbers are split into 16-bit halves (vanilla syncs 16-bit values).
     */
    public static final int DATA_COUNT = 32;   // 29 rift level, 30 rift power, 31 output bonus in percent

    private static class Battery extends EnergyStorage {
        Battery() { super(1_000_000_000, 100_000_000, 0); }
        boolean use(int amount) {
            if (energy < amount) return false;
            energy -= amount;
            return true;
        }
    }

    private final Battery battery = new Battery();
    /** Recipe items. Synced to nearby clients so the renderer can show them orbiting. */
    private final ItemStackHandler filter = new ItemStackHandler(FILTER_SLOTS) {
        @Override protected void onContentsChanged(int slot) { setChanged(); syncToClient(); }
    };
    private final ItemBuffer output = new ItemBuffer(this::setChanged, () -> level != null && level.isClientSide);
    /** slots: 0 efficiency, 1 capacity, 2 multi-item, 3 speed */
    private final ItemStackHandler upgrades = new ItemStackHandler(4) {
        @Override public boolean isItemValid(int slot, ItemStack s) {
            return switch (slot) {
                case 0 -> s.is(StarForge.EFFICIENCY_UPGRADE.get());
                case 1 -> s.is(StarForge.CAPACITY_UPGRADE.get());
                case 2 -> s.is(StarForge.MULTI_UPGRADE.get());
                default -> s.is(StarForge.SPEED_UPGRADE.get());
            };
        }
        @Override public int getSlotLimit(int slot) { return tier().maxUpgrades; }
        @Override protected void onContentsChanged(int slot) { setChanged(); refreshVisuals(); }
    };

    /** Direct connection to an AE2 network, or null when AE2 isn't installed. */
    private final IStorageLink link = Compat.createLink(this);

    private int timer = 0;
    private int workingTicks = 0;
    private long lastBurst = 0;
    private long lastChime = 0;

    // ---- the shared Rift (see RiftNetwork)
    public static final int WAVE_CHARGE = 80, WAVE_TRAVEL = 80;    // ticks: charge up, then fly up the beam
    private int riftPower = 0;
    private boolean riftRegistered = false;
    private float riftGrowth = 0f;      // 0..1, saved on the server by RiftNetwork and synced here
    private long nextWave = 0, pendingBoom = 0, pendingLaunch = 0, pendingTear = 0;
    // client only
    private long waveStart = -1000L;
    private boolean clientRegistered = false;

    // client-only animation state (0 = idle, 1 = fully spun up)
    private float anim = 0, animPrev = 0, spin = 0, spinPrev = 0;

    public final ContainerData data = new ContainerData() {
        @Override public int get(int i) {
            if (i >= 4 && i < 22) {
                long c = output.getCount((i - 4) / 2);
                return (i - 4) % 2 == 0 ? lo(c) : hi(c);
            }
            return switch (i) {
                case 0 -> (int) ((long) battery.getEnergyStored() * 1000 / battery.getMaxEnergyStored());
                case 1 -> timer;
                case 2 -> effectiveInterval();
                case 3 -> workingTicks > 0 ? 1 : 0;
                case 22 -> lo(battery.getEnergyStored());
                case 23 -> hi(battery.getEnergyStored());
                case 24 -> lo(battery.getMaxEnergyStored());
                case 25 -> hi(battery.getMaxEnergyStored());
                case 26 -> lo(costPerCycle(recipeCount()));
                case 27 -> hi(costPerCycle(recipeCount()));
                case 28 -> link == null ? 0 : link.status();
                case 29 -> RiftNetwork.levelOf(riftPower);
                case 30 -> riftPower;
                default -> (int) Math.round(riftBonus() * 100);
            };
        }
        @Override public void set(int i, int v) {}
        @Override public int getCount() { return DATA_COUNT; }
    };

    private static int lo(long v) { return (int) (v & 0xFFFF); }
    private static int hi(long v) { return (int) ((v >> 16) & 0xFFFF); }

    public StarForgeBE(BlockPos pos, BlockState state) {
        super(StarForge.FORGE_BE.get(), pos, state);
    }

    public Tier tier() {
        return ((StarForgeBlock) getBlockState().getBlock()).getTier();
    }

    public ItemStackHandler getFilter() { return filter; }
    public ItemStackHandler getUpgrades() { return upgrades; }
    public ItemBuffer getOutput() { return output; }
    public IEnergyStorage getEnergy() { return battery; }
    public IStorageLink getLink() { return link; }

    public void setOwner(Player player) {
        if (link != null) link.setOwner(player);
    }

    private int count(int upgradeSlot) { return upgrades.getStackInSlot(upgradeSlot).getCount(); }

    public int activeFilterSlots() {
        return Math.min(FILTER_SLOTS, tier().baseSlots + count(2));
    }

    private int recipeCount() {
        int n = 0;
        for (int i = 0; i < activeFilterSlots(); i++)
            if (!filter.getStackInSlot(i).isEmpty()) n++;
        return n;
    }

    /** Ticks per cycle: config x tier x 0.8^speedUpgrades (each Speed upgrade = 20% shorter). */
    public int effectiveInterval() {
        double v = Config.INTERVAL.get() * tier().intervalMult * Math.pow(0.8, count(3));
        return Math.max(1, (int) Math.round(v));
    }

    public long costPerCycle(int recipes) {
        double effMult = Math.max(0.2, 1.0 - 0.1 * count(0));
        double cost = Config.ENERGY_PER_CYCLE.get() * (double) recipes * (1 + count(1)) * effMult * tier().energyMult;
        return Math.min((long) cost, battery.getMaxEnergyStored());
    }

    private static int lvl(int n) { return n <= 0 ? 0 : Math.min(3, 1 + (n - 1) / 3); }

    /** Updates the block's visible indicator lights to match the installed upgrades. */
    private void refreshVisuals() {
        if (level == null || level.isClientSide) return;
        BlockState st = getBlockState();
        BlockState ns = st.setValue(StarForgeBlock.EFF, lvl(count(0)))
                .setValue(StarForgeBlock.CAP, lvl(count(1)))
                .setValue(StarForgeBlock.MULTI, lvl(count(2)))
                .setValue(StarForgeBlock.SPEED, lvl(count(3)));
        if (!ns.equals(st)) level.setBlock(worldPosition, ns, 3);
    }

    private void syncToClient() {
        if (level != null && !level.isClientSide)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    private SimpleParticleType tierParticle() {
        return switch (tier()) {
            case MK1 -> ParticleTypes.ELECTRIC_SPARK;
            case MK2 -> ParticleTypes.FLAME;
            case MK3 -> ParticleTypes.WITCH;
        };
    }

    // ------------------------------------------------------------------ server tick
    public void tick() {
        int interval = effectiveInterval();
        if (++timer >= interval) {
            int slots = recipeCount();
            if (slots == 0) {
                timer = 0;
            } else {
                long cost = costPerCycle(slots);
                if (Config.FREE_POWER.get() || battery.use((int) cost)) {
                    timer = 0;
                    produce((long) (Config.AMOUNT.get() * (double) (1L << count(1)) * tier().amountMult * (1.0 + riftBonus())));
                    workingTicks = Math.max(40, interval + 10);
                    long now = level.getGameTime();
                    if (now - lastChime >= 40) {   // at most one chime every 2 seconds
                        lastChime = now;
                        sound(StarForge.SND_PRODUCE.get(), 0.5f, 0.9f + level.random.nextFloat() * 0.1f);
                    }
                    burst();
                    setChanged();
                } else {
                    timer = interval;
                }
            }
        }

        if (workingTicks > 0) workingTicks--;
        boolean active = workingTicks > 0;
        BlockState st = getBlockState();
        if (st.getValue(StarForgeBlock.ACTIVE) != active) {
            level.setBlock(worldPosition, st.setValue(StarForgeBlock.ACTIVE, active), 3);
            sound(active ? StarForge.SND_START.get() : StarForge.SND_STOP.get(), 0.9f, 1.0f);
        }

        if (active != riftRegistered) {
            riftRegistered = active;
            if (active) {
                boolean first = RiftNetwork.add(this);
                nextWave = level.getGameTime() + 400 + level.random.nextInt(60);
                if (first) pendingTear = level.getGameTime() + 230;      // the Rift rips open at the end of the boot
            } else {
                RiftNetwork.remove(this);
            }
        }
        if (active) {
            RiftNetwork.tick(this);
            riftWaves();
        } else {
            RiftNetwork.idle(this);                  // a switched-off machine keeps its Rift shrinking
        }

        if (link != null) pushToLink();   // every tick: the direct ME link has no per-operation limit
        pushOut();
    }

    /**
     * Every 6-10 seconds: a big charge-up (2.5 s), the release (wave flies up the beam for 2.5 s),
     * and a boom when it strikes the rift.
     */
    private void riftWaves() {
        long now = level.getGameTime();
        if (pendingTear > 0 && now >= pendingTear) {
            pendingTear = 0;
            soundAt(StarForge.SND_RIFT_TEAR.get(), 50, 1.4f, 1.0f);
        }
        if (pendingLaunch > 0 && now >= pendingLaunch) {
            pendingLaunch = 0;
            soundAt(StarForge.SND_RIFT_RELEASE.get(), 4, 1.4f, 1.0f);        // the sharp crack of the release
            soundAt(StarForge.SND_RIFT_LAUNCH.get(), 8, 1.4f, 1.0f);
        }
        if (pendingBoom > 0 && now >= pendingBoom) {
            pendingBoom = 0;
            float pitch = 0.95f + level.random.nextFloat() * 0.1f;
            // three layers of the same strike: the sharp crack, the full boom, and the muffled roll heard from far away
            soundAt(StarForge.SND_RIFT_HIT.get(), 60, 1.4f, pitch);
            soundAt(StarForge.SND_RIFT_BOOM.get(), 40, 1.4f, pitch);
            soundAt(StarForge.SND_RIFT_BOOM_FAR.get(), 40, 1.4f, 1.0f);
        }
        if (now >= nextWave) {
            level.blockEvent(worldPosition, getBlockState().getBlock(), 1, 0);   // tells clients to play the wave
            nextWave = now + 220 + level.random.nextInt(121);
            pendingLaunch = now + WAVE_CHARGE;
            pendingBoom = now + WAVE_CHARGE + WAVE_TRAVEL;
            soundAt(StarForge.SND_RIFT_CHARGE.get(), 4, 1.4f, 1.0f);
        }
    }

    public int getRiftPower() { return riftPower; }

    public float getRiftGrowth() { return riftGrowth; }

    /** Dev: fire a wave on the next tick (while the machine runs). */
    public void forceWave() { nextWave = 0; }

    /** Server: the shared Rift's growth changed; tell the clients. */
    public void setRiftGrowth(float g) {
        if (Math.abs(g - riftGrowth) < 0.0005f) return;
        riftGrowth = g;
        if (!isRemoved()) syncToClient();
    }

    public void setRiftPower(int power) {
        if (power == riftPower) return;
        riftPower = power;
        if (!isRemoved()) syncToClient();
    }

    /** Output bonus from the Rift (0.2 = +20%). */
    public double riftBonus() {
        return Config.RIFT_ENABLED.get() ? Config.RIFT_BONUS.get() * RiftNetwork.levelOf(riftPower) : 0.0;
    }

    private void soundAt(SoundEvent ev, double yOffset, float vol, float pitch) {
        float v = (float) (vol * Config.SOUND_VOLUME.get());
        if (v > 0.001f)
            level.playSound(null, worldPosition.getX() + 0.5, worldPosition.getY() + yOffset, worldPosition.getZ() + 0.5,
                    ev, SoundSource.BLOCKS, v, pitch);
    }

    private void sound(SoundEvent ev, float vol, float pitch) {
        float v = (float) (vol * Config.SOUND_VOLUME.get());
        if (v > 0.001f) level.playSound(null, worldPosition, ev, SoundSource.BLOCKS, v, pitch);
    }

    /** A puff of particles shooting out of the top each time items are made (at most every half second). */
    private void burst() {
        long now = level.getGameTime();
        if (now - lastBurst < 10 || !(level instanceof ServerLevel sl)) return;
        lastBurst = now;
        sl.sendParticles(ParticleTypes.END_ROD, worldPosition.getX() + 0.5, worldPosition.getY() + 1.05,
                worldPosition.getZ() + 0.5, 14, 0.18, 0.05, 0.18, 0.09);
        sl.sendParticles(tierParticle(), worldPosition.getX() + 0.5, worldPosition.getY() + 0.6,
                worldPosition.getZ() + 0.5, 10, 0.5, 0.3, 0.5, 0.04);
    }

    // ------------------------------------------------------------------ client tick (animation state + a few particles)
    /** Camera shake, gathering particles and the wave impact (client side). */
    private void clientEffects(long now, ClientRifts.Cell cell) {
        float near = ShakeState.attenuation(level, worldPosition, 64.0);
        if (animPrev < 0.42f && anim >= 0.42f) ShakeState.add(0.25f * near);                                     // core ignition
        if (animPrev < 0.52f && anim >= 0.52f) ShakeState.add(0.5f * near);                                      // beam launch
        if (animPrev < 0.82f && anim >= 0.82f) ShakeState.add(0.55f * ShakeState.attenuation(level, worldPosition, 96.0));  // beam reaches the rift

        if (waveStart >= 0) {
            long wt = now - waveStart;
            if (wt >= 0 && wt < WAVE_CHARGE) {                                    // charging: the rumble grows and grows
                float wc = wt / (float) WAVE_CHARGE;
                ShakeState.rumble((0.06f + 0.55f * wc * wc) * near);
                double cx = worldPosition.getX() + 0.5, cy = worldPosition.getY() + 1.3, cz = worldPosition.getZ() + 0.5;
                int n = 2 + (int) (wc * 6);
                for (int i = 0; i < n; i++) {                                     // energy flooding inward
                    double ang = level.random.nextDouble() * Math.PI * 2, r = 3.0 + level.random.nextDouble() * 1.5;
                    double px = cx + Math.cos(ang) * r, py = cy + (level.random.nextDouble() - 0.3) * 2.2, pz = cz + Math.sin(ang) * r;
                    level.addParticle(ParticleTypes.END_ROD, px, py, pz, (cx - px) * 0.09, (cy - py) * 0.09, (cz - pz) * 0.09);
                }
            }
            if (wt == WAVE_CHARGE) {                                              // release!
                ShakeState.add(0.65f * near);
                ClientAudio.startWave(this);                                      // a sound that rides the wave up the beam
            }
            if (wt == WAVE_CHARGE + WAVE_TRAVEL) {                                // the wave strikes the rift
                if (cell != null) cell.impact(now);
                ShakeState.add(1.0f * ShakeState.attenuation(level, worldPosition, 180.0));
            }
        }
    }

    public float getAnim(float partial) { return animPrev + (anim - animPrev) * partial; }
    /** Accumulated rotation (degrees); speeds up and slows down smoothly with the boot progress. */
    public float getSpin(float partial) { return spinPrev + (spin - spinPrev) * partial; }
    /** Game time (client) when the current wave began charging. */
    public long getWaveStart() { return waveStart; }

    /** Server -> client: "a wave starts now". */
    @Override
    public boolean triggerEvent(int id, int param) {
        if (id == 1) {
            // Returning true on the SERVER is what makes the game send this event to the players' clients.
            if (level != null && level.isClientSide) waveStart = level.getGameTime();
            return true;
        }
        return super.triggerEvent(id, param);
    }

    public void clientTick() {
        if (level == null) return;
        boolean active = getBlockState().getValue(StarForgeBlock.ACTIVE);
        animPrev = anim;
        spinPrev = spin;
        // slow cinematic boot: 16 seconds to fully spin up, 8 seconds to wind down
        anim = Mth.clamp(anim + (active ? 1f / 320f : -1f / 160f), 0f, 1f);
        spin += anim * 2f;

        boolean on = anim > 0.02f || riftGrowth > 0.004f;     // a grown Rift lingers (and shrinks) after the machine stops
        if (on != clientRegistered) {
            clientRegistered = on;
            ClientRifts.set(this, on);
        }
        long now = level.getGameTime();
        ClientRifts.Cell cell = ClientRifts.cell(worldPosition, now);
        clientEffects(now, cell);
        if (!active) return;

        if (anim < 0.5f) return;
        long t = level.getGameTime();
        double cx = worldPosition.getX() + 0.5, cz = worldPosition.getZ() + 0.5;
        double cy = worldPosition.getY() + 0.55;
        double a = t * 0.3;
        level.addParticle(tierParticle(), cx + Math.cos(a) * 0.6, cy + Math.sin(t * 0.12) * 0.35, cz + Math.sin(a) * 0.6,
                -Math.sin(a) * 0.03, 0.0, Math.cos(a) * 0.03);
    }

    // ------------------------------------------------------------------ output
    private void produce(long amount) {
        for (int i = 0; i < activeFilterSlots(); i++) {
            ItemStack wanted = filter.getStackInSlot(i);
            if (!wanted.isEmpty()) output.add(wanted, amount);
        }
    }

    /** Sends everything in the buffer straight into the AE2 network (if connected and powered). */
    private void pushToLink() {
        for (int i = 0; i < output.getSlots(); i++) {
            long c = output.getCount(i);
            if (c <= 0) continue;
            long done = link.insert(output.getTemplate(i), c);
            if (done > 0) output.remove(i, done);
        }
    }

    /** Pushes up to 32 stacks per slot per tick into every neighbouring inventory (chest, ME Interface, ...). */
    private void pushOut() {
        for (Direction dir : Direction.values()) {
            IItemHandler target = level.getCapability(Capabilities.ItemHandler.BLOCK,
                    worldPosition.relative(dir), dir.getOpposite());
            if (target == null) continue;
            for (int i = 0; i < output.getSlots(); i++) {
                for (int k = 0; k < 32; k++) {
                    ItemStack stack = output.extractItem(i, 64, true);
                    if (stack.isEmpty()) break;
                    ItemStack rest = ItemHandlerHelper.insertItem(target, stack, false);
                    int moved = stack.getCount() - rest.getCount();
                    if (moved <= 0) break;
                    output.extractItem(i, moved, false);
                    if (!rest.isEmpty()) break;
                }
            }
        }
    }

    /** Drops upgrades, plus up to 1024 of each buffered item (the rest is lost - empty it first!). */
    public void dropContents(Level level, BlockPos pos) {
        for (int i = 0; i < upgrades.getSlots(); i++)
            Block.popResource(level, pos, upgrades.getStackInSlot(i));
        for (int i = 0; i < output.getSlots(); i++) {
            for (int k = 0; k < 16; k++) {
                ItemStack s = output.extractItem(i, 64, false);
                if (s.isEmpty()) break;
                Block.popResource(level, pos, s);
            }
        }
    }

    // ------------------------------------------------------------------ lifecycle / saving / syncing
    @Override
    public void clearRemoved() {
        super.clearRemoved();
        RiftNetwork.present(this);                  // server: this machine now exists in its area
        if (link != null) link.onLoad();
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        cleanup();
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        RiftNetwork.gone(this);
        cleanup();
    }

    private void cleanup() {
        if (level != null) {
            if (level.isClientSide) {
                ClientRifts.set(this, false);
                clientRegistered = false;
            } else if (riftRegistered) {
                riftRegistered = false;
                RiftNetwork.remove(this);
            }
        }
        if (link != null) link.onRemoved();
    }

    @Override
    public Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new StarForgeMenu(id, inv, this, data);
    }

    /** Only the recipe items are sent to clients (the renderer shows them orbiting the core). */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider reg) {
        CompoundTag tag = new CompoundTag();
        tag.put("filter", filter.serializeNBT(reg));
        tag.putInt("riftPower", riftPower);
        tag.putFloat("riftGrowth", riftGrowth);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Incremental updates (sendBlockUpdated) must go through handleUpdateTag too, or riftPower/riftGrowth never reach the client. */
    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider reg) {
        CompoundTag tag = pkt.getTag();
        if (!tag.isEmpty()) handleUpdateTag(tag, reg);
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider reg) {
        loadHandler(filter, reg, tag.getCompound("filter"), FILTER_SLOTS);
        riftPower = tag.getInt("riftPower");
        riftGrowth = tag.getFloat("riftGrowth");
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider reg) {
        super.saveAdditional(tag, reg);
        tag.put("energy", battery.serializeNBT(reg));
        tag.put("buffer", output.save(reg));
        tag.put("filter", filter.serializeNBT(reg));
        tag.put("upgrades", upgrades.serializeNBT(reg));
        if (link != null) link.save(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider reg) {
        super.loadAdditional(tag, reg);
        Tag e = tag.get("energy");
        if (e != null) battery.deserializeNBT(reg, e);
        output.load(reg, tag.getList("buffer", Tag.TAG_COMPOUND));
        loadHandler(filter, reg, tag.getCompound("filter"), FILTER_SLOTS);
        loadHandler(upgrades, reg, tag.getCompound("upgrades"), 4);
        if (link != null) link.load(tag);
    }

    /** Loads saved items, then forces the handler to the current size (older saves had fewer slots). */
    private static void loadHandler(ItemStackHandler h, HolderLookup.Provider reg, CompoundTag tag, int size) {
        h.deserializeNBT(reg, tag);
        if (h.getSlots() != size) {
            ItemStack[] old = new ItemStack[h.getSlots()];
            for (int i = 0; i < old.length; i++) old[i] = h.getStackInSlot(i);
            h.setSize(size);
            for (int i = 0; i < Math.min(old.length, size); i++) h.setStackInSlot(i, old[i]);
        }
    }
}
