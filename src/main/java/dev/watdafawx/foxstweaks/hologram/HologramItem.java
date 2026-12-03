package dev.watdafawx.foxstweaks.hologram;

import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.List;

/**
 * The Hologram Wand: reusable, never consumed. Right-click a block to project a hologram of it on
 * the touched face and open the editor; right-click an existing hologram to edit it; sneak and
 * right-click one to remove it.
 *
 * <p>Which hologram was clicked is decided on the server by re-running {@link HologramPick} against
 * the saved list with the player's eye and look direction - there is no marker entity to hit, so the
 * server has to do that test itself rather than trust a client-sent id.
 */
public class HologramItem extends Item {
    public HologramItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.foxstweaks.hologram_wand.desc1").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("item.foxstweaks.hologram_wand.desc2").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.foxstweaks.hologram_wand.desc3").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.foxstweaks.hologram_wand.desc5").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.foxstweaks.hologram_wand.desc4").withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null)
            return InteractionResult.PASS;

        if (level.isClientSide()) {
            // Pasting is client-driven: the clipboard is client state, so the client has to send the
            // create. Guarded by dist because HologramClient is a client-only class.
            if (FMLEnvironment.dist.isClient())
                dev.watdafawx.foxstweaks.client.HologramClient.onWandUseOn(context);
            return InteractionResult.SUCCESS;
        }

        if (!(level instanceof ServerLevel server))
            return InteractionResult.SUCCESS;

        if (!ServerConfig.hologramsEnabled()) {
            player.displayClientMessage(
                    Component.literal("Holograms are disabled on this server.").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }

        HologramSpec hit = pick(server, player);
        if (hit != null)
            return useOnHologram(server, player, hit);

        // Sneak + right-click a block is the paste gesture, and only the client knows whether it has a
        // clipboard; the create arrives as its own payload. Never also project the clicked block here.
        if (player.isShiftKeyDown())
            return InteractionResult.CONSUME;

        if (Holograms.capacityLeft(server) <= 0) {
            player.displayClientMessage(
                    Component.literal("This dimension has reached its hologram limit.").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }

        // Offhand block + wand in main hand: place that block flush on the exact clicked surface (slabs, carpets,
        // tables, walls) off-grid, and open straight into the editor with no "What do you want to make?" popup.
        ItemStack offhand = context.getHand() == InteractionHand.MAIN_HAND ? player.getOffhandItem() : ItemStack.EMPTY;
        if (!offhand.isEmpty() && offhand.getItem() instanceof net.minecraft.world.item.BlockItem blockItem) {
            BlockState placed = null;
            net.minecraft.nbt.CompoundTag explicitBe = null;
            String partName = null;
            if (net.neoforged.fml.ModList.get().isLoaded("immersive_furniture")) {
                var f = dev.watdafawx.foxstweaks.compat.ImmersiveFurnitureCompat.fromItem(offhand, player);
                if (f != null) {
                    placed = f.state();
                    explicitBe = f.beData();
                    partName = f.name();
                }
            }
            if (placed == null) {
                var hitResult = new net.minecraft.world.phys.BlockHitResult(
                        context.getClickLocation(), context.getClickedFace(), context.getClickedPos(), context.isInside());
                var placeCtx = new net.minecraft.world.item.context.BlockPlaceContext(
                        server, player, InteractionHand.OFF_HAND, offhand, hitResult);
                placed = blockItem.getBlock().getStateForPlacement(placeCtx);
                if (placed == null)
                    placed = blockItem.getBlock().defaultBlockState();
            }
            if (!HologramStates.nameOf(placed).isEmpty()) {
                Vec3 loc = context.getClickLocation();
                var face = context.getClickedFace();
                double cx = loc.x + face.getStepX() * 0.5;
                double cy = face == net.minecraft.core.Direction.UP ? loc.y
                        : face == net.minecraft.core.Direction.DOWN ? loc.y - 1.0
                        : loc.y - 0.5;
                double cz = loc.z + face.getStepZ() * 0.5;
                BlockPos anchor = BlockPos.containing(cx, cy, cz);
                float offX = snap16((float) (cx - (anchor.getX() + 0.5)));
                float offY = face == net.minecraft.core.Direction.UP || face == net.minecraft.core.Direction.DOWN
                        ? (float) (cy - anchor.getY())
                        : snap16((float) (cy - anchor.getY()));
                float offZ = snap16((float) (cz - (anchor.getZ() + 0.5)));
                HologramSpec created = Holograms.createAt(server, anchor, offX, offY, offZ, placed, explicitBe, partName, player);
                server.playSound(null, anchor, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7F, 1.2F);
                HologramNetwork.openEditor((ServerPlayer) player, created, false);
                return InteractionResult.CONSUME;
            }
        }

        BlockPos target = context.getClickedPos().relative(context.getClickedFace());
        BlockPos sourcePos = context.getClickedPos();
        BlockState shown = server.getBlockState(sourcePos);
        if (net.neoforged.fml.ModList.get().isLoaded("immersive_furniture")) {
            sourcePos = dev.watdafawx.foxstweaks.compat.ImmersiveFurnitureCompat.resolveBasePos(server, sourcePos, shown);
            shown = server.getBlockState(sourcePos);
        }
        if (HologramStates.nameOf(shown).isEmpty())
            return InteractionResult.FAIL;

        // The clicked block is the data source: a chest keeps its contents and open state, a sign its text.
        HologramSpec created = Holograms.create(server, target, shown, sourcePos, player);
        server.playSound(null, target, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7F, 1.2F);
        HologramNetwork.openEditor((ServerPlayer) player, created, true);
        return InteractionResult.CONSUME;
    }

    private static float snap16(float v) {
        return Math.round(v * 16.0F) / 16.0F;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide()) {
            if (FMLEnvironment.dist.isClient())
                dev.watdafawx.foxstweaks.client.HologramClient.onWandUseAir();
            return InteractionResultHolder.success(player.getItemInHand(hand));
        }
        if (!(level instanceof ServerLevel server))
            return InteractionResultHolder.success(player.getItemInHand(hand));

        HologramSpec hit = pick(server, player);
        if (hit == null)
            return InteractionResultHolder.pass(player.getItemInHand(hand));

        useOnHologram(server, player, hit);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    private record ArmedDelete(String id, long untilMs) {
    }

    private static final long DELETE_ARM_MS = 3000L;
    private static final java.util.Map<java.util.UUID, ArmedDelete> ARMED_DELETE = new java.util.HashMap<>();

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player,
                                                  net.minecraft.world.entity.LivingEntity target, InteractionHand hand) {
        if (target instanceof Player)
            return InteractionResult.PASS;
        Level level = player.level();
        if (level.isClientSide())
            return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel server))
            return InteractionResult.PASS;
        if (!ServerConfig.hologramsEnabled()) {
            player.displayClientMessage(
                    Component.literal("Holograms are disabled on this server.").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }
        if (Holograms.capacityLeft(server) <= 0) {
            player.displayClientMessage(
                    Component.literal("This dimension has reached its hologram limit.").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }
        var key = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(target.getType());
        if (key == null)
            return InteractionResult.PASS;
        BlockPos pos = target.blockPosition();
        HologramSpec created = Holograms.createFromEntity(server, pos, key.toString(), new net.minecraft.nbt.CompoundTag(), player);
        server.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7F, 1.2F);
        HologramNetwork.openEditor((ServerPlayer) player, created);
        return InteractionResult.CONSUME;
    }

    /**
     * The wand click Create swallowed: Create's client handler cancels the use key whenever the look ray touches a
     * contraption block, so a hologram riding a train never reached {@link #use} / {@link #useOn}. The client
     * sends this instead, and the server re-picks from the player's own eye and look like any other click.
     */
    public static void wandClick(ServerPlayer player) {
        ServerLevel server = player.serverLevel();
        if (!ServerConfig.hologramsEnabled())
            return;
        if (!(player.getMainHandItem().getItem() instanceof HologramItem)
                && !(player.getOffhandItem().getItem() instanceof HologramItem))
            return;
        HologramSpec hit = pick(server, player);
        if (hit != null)
            useOnHologram(server, player, hit);
    }

    private static InteractionResult useOnHologram(ServerLevel server, Player player, HologramSpec spec) {
        if (player.isShiftKeyDown()) {
            long now = System.currentTimeMillis();
            ArmedDelete prev = ARMED_DELETE.get(player.getUUID());
            if (prev == null || !prev.id().equals(spec.id()) || now > prev.untilMs()) {
                ARMED_DELETE.put(player.getUUID(), new ArmedDelete(spec.id(), now + DELETE_ARM_MS));
                player.displayClientMessage(
                        Component.literal("Sneak + right-click again to delete '" + spec.id() + "'.").withStyle(ChatFormatting.YELLOW), true);
                return InteractionResult.CONSUME;
            }
            ARMED_DELETE.remove(player.getUUID());
            Holograms.remove(server, spec.id());
            server.playSound(null, spec.pos(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.7F, 1.35F);
            player.displayClientMessage(
                    Component.literal("Removed hologram '" + spec.id() + "'.").withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }

        ARMED_DELETE.remove(player.getUUID());
        HologramNetwork.openEditor((ServerPlayer) player, spec);
        return InteractionResult.CONSUME;
    }

    private static HologramSpec pick(ServerLevel server, Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        return HologramPick.pick(server, eye, look, Holograms.REACH, Holograms.list(server));
    }
}
