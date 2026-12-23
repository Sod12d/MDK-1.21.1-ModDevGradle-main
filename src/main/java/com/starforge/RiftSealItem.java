package com.starforge;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * The Rift Seal: hold it up under a Rift to close it. A Rift that is more than half grown stays open for ever on its own; this is the
 * only way to shut it. The Rift then closes slowly (cracks healing, tendrils drawn back, the eye shutting), over about a minute. Switch
 * the machine off, or it will start to grow again after a few minutes.
 */
public class RiftSealItem extends Item {
    public RiftSealItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel sl) {
            if (RiftNetwork.riftAbove(sl, player.position()) == Long.MIN_VALUE) {
                player.displayClientMessage(Component.translatable("message.starforge.no_rift"), true);
                return InteractionResultHolder.fail(stack);
            }
            sl.playSound(null, player.blockPosition(), StarForge.SND_RIFT_SEAL.get(), SoundSource.PLAYERS, 1.0f, 1.0f);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 70;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level instanceof ServerLevel sl && entity instanceof Player player) {
            long key = RiftNetwork.riftAbove(sl, player.position());
            if (key != Long.MIN_VALUE && RiftNetwork.seal(sl, key)) {
                sl.playSound(null, player.blockPosition(), StarForge.SND_RIFT_THUNDER.get(), SoundSource.PLAYERS, 0.8f, 0.7f);
                player.displayClientMessage(Component.translatable("message.starforge.sealing"), true);
                if (!player.getAbilities().instabuild) stack.shrink(1);
            }
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.starforge.rift_seal").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("tooltip.starforge.rift_seal.2").withStyle(ChatFormatting.DARK_GRAY));
    }
}
