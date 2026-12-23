package com.starforge;

import java.util.function.Supplier;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(StarForge.MODID)
public class StarForge {
    public static final String MODID = "starforge";

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, MODID);
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, MODID);

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, MODID);

    // Sounds. The number is how far (in blocks) the server sends the sound; it must match "attenuation_distance" in sounds.json.
    public static final Supplier<SoundEvent> SND_HUM = sound("forge_hum", 48);
    public static final Supplier<SoundEvent> SND_HUM_FAR = sound("forge_hum_far", 160);
    public static final Supplier<SoundEvent> SND_PRODUCE = sound("forge_produce", 24);
    public static final Supplier<SoundEvent> SND_START = sound("forge_start", 56);
    public static final Supplier<SoundEvent> SND_STOP = sound("forge_stop", 56);
    public static final Supplier<SoundEvent> SND_RIFT_CHARGE = sound("rift_charge", 90);
    public static final Supplier<SoundEvent> SND_RIFT_LAUNCH = sound("rift_launch", 120);
    public static final Supplier<SoundEvent> SND_RIFT_COLLAPSE = sound("rift_collapse", 140);
    public static final Supplier<SoundEvent> SND_RIFT_HEART = sound("rift_heart", 180);
    public static final Supplier<SoundEvent> SND_RIFT_AWAKEN = sound("rift_awaken", 400);
    public static final Supplier<SoundEvent> SND_RIFT_METEOR_FALL = sound("rift_meteor_fall", 200);
    public static final Supplier<SoundEvent> SND_RIFT_SEAL = sound("rift_seal", 80);
    public static final Supplier<SoundEvent> SND_RIFT_EYE = sound("rift_eye", 220);
    public static final Supplier<SoundEvent> SND_RIFT_WHISPERS = sound("rift_whispers", 120);
    public static final Supplier<SoundEvent> SND_RIFT_THUNDER = sound("rift_thunder", 220);
    public static final Supplier<SoundEvent> SND_RIFT_BOLT_CHARGE = sound("rift_bolt_charge", 90);
    public static final Supplier<SoundEvent> SND_RIFT_RELEASE = sound("rift_release", 120);
    public static final Supplier<SoundEvent> SND_RIFT_WAVE = sound("rift_wave", 300);
    public static final Supplier<SoundEvent> SND_RIFT_HIT = sound("rift_hit", 110);
    public static final Supplier<SoundEvent> SND_RIFT_BOOM = sound("rift_boom", 110);
    public static final Supplier<SoundEvent> SND_RIFT_BOOM_FAR = sound("rift_boom_far", 520);
    public static final Supplier<SoundEvent> SND_RIFT_TEAR = sound("rift_tear", 400);
    public static final Supplier<SoundEvent> SND_RIFT_AMBIENT = sound("rift_ambient", 128);
    public static final Supplier<SoundEvent> SND_RIFT_AMBIENT_FAR = sound("rift_ambient_far", 520);
    public static final Supplier<SoundEvent> SND_TENDRIL_AMBIENT = sound("tendril_ambient", 64);
    public static final Supplier<SoundEvent> SND_TENDRIL_ATTACK = sound("tendril_attack", 64);
    public static final Supplier<SoundEvent> SND_TENDRIL_HURT = sound("tendril_hurt", 48);
    public static final Supplier<SoundEvent> SND_TENDRIL_DEATH = sound("tendril_death", 80);

    private static Supplier<SoundEvent> sound(String name, float range) {
        return SOUNDS.register(name, () ->
                SoundEvent.createFixedRangeEvent(ResourceLocation.fromNamespaceAndPath(MODID, name), range));
    }

    /** What is left of a Rift after its last machine is broken: it keeps drawing the Rift while it slowly closes. */
    public static final Supplier<EntityType<RiftRemnant>> REMNANT = ENTITIES.register("rift_remnant",
            () -> EntityType.Builder.<RiftRemnant>of(RiftRemnant::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f).clientTrackingRange(32).updateInterval(20).fireImmune().noSummon()
                    .build("rift_remnant"));

    /** A bolt of the Rift's storms: strikes from a crack to the ground after a short telegraph. */
    public static final Supplier<EntityType<RiftBolt>> BOLT = ENTITIES.register("rift_bolt",
            () -> EntityType.Builder.<RiftBolt>of(RiftBolt::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f).clientTrackingRange(32).updateInterval(20).fireImmune().noSummon()
                    .build("rift_bolt"));

    /** A star falling out of a crack. */
    public static final Supplier<EntityType<RiftMeteor>> METEOR = ENTITIES.register("rift_meteor",
            () -> EntityType.Builder.<RiftMeteor>of(RiftMeteor::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f).clientTrackingRange(32).updateInterval(20).fireImmune().noSummon()
                    .build("rift_meteor"));

    /** A creature from the other world, come through a wide-open Rift. */
    public static final Supplier<EntityType<RiftVisitor>> VISITOR = ENTITIES.register("rift_visitor",
            () -> EntityType.Builder.<RiftVisitor>of(RiftVisitor::new, MobCategory.MONSTER)
                    .sized(1.1f, 1.1f).clientTrackingRange(12).updateInterval(2).fireImmune().noSummon()
                    .build("rift_visitor"));

    public static final Supplier<EntityType<RiftTendril>> TENDRIL = ENTITIES.register("rift_tendril",
            () -> EntityType.Builder.<RiftTendril>of(RiftTendril::new, MobCategory.MONSTER)
                    .sized(1.6f, 1.6f).clientTrackingRange(12).updateInterval(2).fireImmune().noSummon()
                    .build("rift_tendril"));

    // --- Star Forge machines (three tiers)
    private static DeferredBlock<StarForgeBlock> forgeBlock(String name, Tier tier) {
        return BLOCKS.registerBlock(name, p -> new StarForgeBlock(p, tier),
                BlockBehaviour.Properties.of().strength(3f).sound(SoundType.METAL).noOcclusion()
                        .lightLevel(s -> s.getValue(StarForgeBlock.ACTIVE) ? 12 : 0));
    }

    private static DeferredItem<BlockItem> forgeItem(String name, DeferredBlock<StarForgeBlock> block, Tier tier) {
        return ITEMS.<BlockItem>registerItem(name, p -> new ForgeBlockItem(block.get(), p, tier));
    }

    private static DeferredItem<Item> upgrade(String name) {
        return ITEMS.<Item>registerItem(name, p -> new TooltipItem(p, "tooltip.starforge." + name));
    }

    public static final DeferredBlock<StarForgeBlock> FORGE_BLOCK = forgeBlock("star_forge", Tier.MK1);
    public static final DeferredBlock<StarForgeBlock> FORGE2_BLOCK = forgeBlock("star_forge_mk2", Tier.MK2);
    public static final DeferredBlock<StarForgeBlock> FORGE3_BLOCK = forgeBlock("star_forge_mk3", Tier.MK3);
    public static final DeferredItem<BlockItem> FORGE_ITEM = forgeItem("star_forge", FORGE_BLOCK, Tier.MK1);
    public static final DeferredItem<BlockItem> FORGE2_ITEM = forgeItem("star_forge_mk2", FORGE2_BLOCK, Tier.MK2);
    public static final DeferredItem<BlockItem> FORGE3_ITEM = forgeItem("star_forge_mk3", FORGE3_BLOCK, Tier.MK3);

    // --- Upgrades
    public static final DeferredItem<Item> EFFICIENCY_UPGRADE = upgrade("efficiency_upgrade");
    public static final DeferredItem<Item> CAPACITY_UPGRADE = upgrade("capacity_upgrade");
    public static final DeferredItem<Item> MULTI_UPGRADE = upgrade("multi_upgrade");
    public static final DeferredItem<Item> SPEED_UPGRADE = upgrade("speed_upgrade");

    // --- TESTING: infinite power block (delete these lines later if you don't want it in the final mod)
    public static final DeferredBlock<Block> CREATIVE_POWER_BLOCK = BLOCKS.registerBlock("creative_power",
            CreativePowerBlock::new,
            BlockBehaviour.Properties.of().strength(3f).sound(SoundType.METAL).lightLevel(s -> 8));
    public static final DeferredItem<BlockItem> CREATIVE_POWER_ITEM =
            ITEMS.registerSimpleBlockItem("creative_power", CREATIVE_POWER_BLOCK);

    // --- the other world leaking in
    public static final DeferredBlock<Block> RIFT_SCAR_BLOCK = BLOCKS.registerBlock("rift_scar", RiftScarBlock::new,
            BlockBehaviour.Properties.of().strength(2.0f, 6.0f).sound(SoundType.AMETHYST).lightLevel(s -> 7).randomTicks());
    public static final DeferredItem<BlockItem> RIFT_SCAR_ITEM = ITEMS.registerSimpleBlockItem("rift_scar", RIFT_SCAR_BLOCK);
    public static final DeferredItem<Item> STAR_SHARD = ITEMS.registerSimpleItem("star_shard");
    public static final DeferredItem<Item> RIFT_SEAL = ITEMS.registerItem("rift_seal", RiftSealItem::new, new Item.Properties().stacksTo(1));

    public static final Supplier<BlockEntityType<StarForgeBE>> FORGE_BE = BLOCK_ENTITIES.register("star_forge",
            () -> BlockEntityType.Builder.of(StarForgeBE::new,
                    FORGE_BLOCK.get(), FORGE2_BLOCK.get(), FORGE3_BLOCK.get()).build(null));
    public static final Supplier<BlockEntityType<CreativePowerBE>> CREATIVE_POWER_BE =
            BLOCK_ENTITIES.register("creative_power",
                    () -> BlockEntityType.Builder.of(CreativePowerBE::new, CREATIVE_POWER_BLOCK.get()).build(null));

    public static final Supplier<MenuType<StarForgeMenu>> FORGE_MENU = MENUS.register("star_forge",
            () -> IMenuTypeExtension.create(StarForgeMenu::new));

    public static final Supplier<CreativeModeTab> MAIN_TAB = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.starforge"))
                    .icon(() -> new ItemStack(FORGE_ITEM.get()))
                    .displayItems((params, out) -> {
                        out.accept(FORGE_ITEM.get());
                        out.accept(FORGE2_ITEM.get());
                        out.accept(FORGE3_ITEM.get());
                        out.accept(EFFICIENCY_UPGRADE.get());
                        out.accept(CAPACITY_UPGRADE.get());
                        out.accept(MULTI_UPGRADE.get());
                        out.accept(SPEED_UPGRADE.get());
                        out.accept(CREATIVE_POWER_ITEM.get()); // testing block
                        out.accept(STAR_SHARD.get());
                        out.accept(RIFT_SEAL.get());
                        out.accept(RIFT_SCAR_ITEM.get());
                    })
                    .build());

    public StarForge(IEventBus bus, ModContainer container) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        MENUS.register(bus);
        TABS.register(bus);
        SOUNDS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(this::registerCaps);
        bus.addListener((EntityAttributeCreationEvent event) -> { event.put(TENDRIL.get(), RiftTendril.attributes().build()); event.put(VISITOR.get(), RiftVisitor.attributes().build()); });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> RiftNetwork.clear());
        container.registerConfig(ModConfig.Type.SERVER, Config.SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
    }

    private void registerCaps(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, FORGE_BE.get(), (be, side) -> be.getOutput());
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, FORGE_BE.get(), (be, side) -> be.getEnergy());
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, CREATIVE_POWER_BE.get(),
                (be, side) -> CreativePowerBE.INFINITE);
        Compat.registerCaps(event);
    }
}
