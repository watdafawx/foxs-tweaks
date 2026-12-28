package dev.watdafawx.foxstweaks.quantum;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.IPatternDetails.IInput;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.GenericStack;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import appeng.menu.implementations.UpgradeableMenu;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/** The AE2 Crafting Card for AdvancedAE's Quantum Crafter: whether it applies, its registration, and the status packet. Only loaded with AdvancedAE. */
public final class QuantumCrafters {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation CRAFTER = ResourceLocation.parse("advanced_ae:quantum_crafter");
    /** Every method of AdvancedAE's {@code CraftingJob} we call. When one is gone the card stays off instead of crashing a tick. */
    private static final Map<String, Class<?>[]> CALLED = Map.of(
            "minimumInputToKeep", new Class<?>[] {IInput.class},
            "requiredInputTotal", new Class<?>[] {GenericStack.class, int.class},
            "isInputConsumed", new Class<?>[] {GenericStack.class},
            "outputAmountPerCraft", new Class<?>[] {GenericStack.class});

    /** This mod does the same. The mixin asks while the game loads, before {@link #active}. */
    private static final boolean STANDS_DOWN = ModList.get().isLoaded("advancedae_addon");
    private static boolean registered;
    /** Omnisequence locks recipes until they are researched. */
    @Nullable
    private static MethodHandle hasLocks, unlocked;

    /** Set by the client; the server never calls it. */
    public static Consumer<Statuses> client = payload -> {
    };

    private static final Map<Player, Statuses> TOLD = new WeakHashMap<>();

    /** The state of every pattern slot of the open crafter; empty when it has no Crafting Card. */
    public record Statuses(int containerId, List<CrafterStatus> slots) implements CustomPacketPayload {
        public static final Type<Statuses> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "quantum_crafter_status"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Statuses> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Statuses::containerId, CrafterStatus.CODEC.apply(ByteBufCodecs.list()), Statuses::slots, Statuses::new);

        @Override
        public Type<Statuses> type() {
            return TYPE;
        }
    }

    private QuantumCrafters() {
    }

    public static void init(IEventBus modBus) {
        if (STANDS_DOWN) {
            LOG.info("Quantum Crafter: AdvancedAE Addon is installed and brings its own Crafting Card support, leaving it alone");
            return;
        }

        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").optional()
                .playToClient(Statuses.TYPE, Statuses.CODEC, (payload, context) -> client.accept(payload)));
        // After every mod's common setup: AdvancedAE or another addon may bring the card itself one day.
        modBus.addListener((FMLLoadCompleteEvent event) -> event.enqueueWork(QuantumCrafters::register));
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 5 == 0)
                tell(player);
        });
    }

    private static void register() {
        var crafter = BuiltInRegistries.ITEM.get(CRAFTER);

        if (!Config.QUANTUM_CRAFTER_CRAFTING_CARD.get() || crafter == Items.AIR)
            return;

        if (Upgrades.getMaxInstallable(AEItems.CRAFTING_CARD, crafter) > 0) {
            LOG.info("Quantum Crafter: something else already lets it take the Crafting Card, leaving it alone");
            return;
        }

        if (!fits())
            return;

        if (ModList.get().isLoaded("molecularmanipulator"))
            findLocks();

        Upgrades.add(AEItems.CRAFTING_CARD, crafter, 1);
        registered = true;
    }

    /** This AdvancedAE is one we know: the mixin went in and what we call is there. */
    private static boolean fits() {
        try {
            var machine = Class.forName("net.pedroksl.advanced_ae.common.entities.QuantumCrafterEntity");
            var job = Class.forName(machine.getName() + "$CraftingJob");

            if (!QuantumCrafter.class.isAssignableFrom(machine))
                throw new NoSuchMethodException("the mixin did not apply");

            for (var called : CALLED.entrySet())
                job.getMethod(called.getKey(), called.getValue());

            // Where the mixin hooks in.
            machine.getDeclaredMethod("tickingRequest", IGridNode.class, int.class);
            machine.getDeclaredMethod("maximumCraftableAmount", job);
            machine.getDeclaredMethod("performCraft", job, int.class);
            machine.getDeclaredMethod("saveAdditional", CompoundTag.class, HolderLookup.Provider.class);
            machine.getDeclaredMethod("loadTag", CompoundTag.class, HolderLookup.Provider.class);
            machine.getDeclaredMethod("addAdditionalDrops", Level.class, BlockPos.class, List.class);

            job.getField("pattern");
            job.getField("limitMaxOutput");
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Quantum Crafter: this AdvancedAE works differently, so it takes no Crafting Card: {}", e.toString());
            return false;
        }
    }

    private static void findLocks() {
        try {
            var locks = Class.forName("com.atir.molecularmanipulator.recipelock.RecipeLocks");
            var lookup = MethodHandles.publicLookup();
            hasLocks = lookup.findStatic(locks, "hasRules", MethodType.methodType(boolean.class, Level.class));
            unlocked = lookup.findStatic(locks, "allowedPattern", MethodType.methodType(boolean.class, BlockEntity.class, IPatternDetails.class));
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Quantum Crafter: cannot ask Omnisequence for locked recipes: {}", e.toString());
        }
    }

    /** Its lock stops the crafter itself. Asked here too, so that nothing is ordered for a recipe that will not run. */
    static boolean locked(BlockEntity machine, IPatternDetails pattern) {
        if (unlocked == null)
            return false;

        try {
            return (boolean) hasLocks.invokeExact(machine.getLevel()) && !(boolean) unlocked.invokeExact(machine, pattern);
        } catch (Throwable e) {
            LOG.warn("Quantum Crafter: Omnisequence did not answer", e);
            unlocked = null;
            return false;
        }
    }

    /** Whether the crafter gets its sixth slot. Kept with the config off: a card in it would be lost otherwise. */
    public static boolean sixthSlot() {
        return !STANDS_DOWN;
    }

    static boolean active() {
        return registered && Config.QUANTUM_CRAFTER_CRAFTING_CARD.get();
    }

    private static void tell(ServerPlayer player) {
        // Not through QuantumCrafterMenu: its getHost needs a library of AdvancedAE's that we do not compile against.
        if (!(player.containerMenu instanceof UpgradeableMenu<?> menu) || !((Object) menu.getHost() instanceof QuantumCrafter crafter)
                || !player.connection.hasChannel(Statuses.TYPE))
            return;

        var now = new Statuses(menu.containerId, crafter.foxstweaks$orders().statuses());
        var before = TOLD.put(player, now);

        if (!now.equals(before) && !(now.slots().isEmpty() && (before == null || before.containerId() != now.containerId())))
            PacketDistributor.sendToPlayer(player, now);
    }
}
