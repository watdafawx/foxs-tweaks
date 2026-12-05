package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Ways into the Data Workbench: {@link FoxsTweaksKeys#OPEN_DATA_WORKBENCH} in the world (held item) or over a
 * container screen (hovered slot, else held), and the client command {@code /foxstweaks workbench [item]}.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class DataWorkbenchKeyHandler {
    /** A command's screen opens a tick later: the chat screen closes itself right after the command runs. */
    private static ItemStack pending;

    private DataWorkbenchKeyHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        if (pending != null && mc.screen == null) {
            DataWorkbenchScreen.open(pending, null);
            pending = null;
        }

        while (FoxsTweaksKeys.OPEN_DATA_WORKBENCH.consumeClick()) {
            if (mc.player != null && mc.screen == null)
                DataWorkbenchScreen.open(held(mc), null);
        }
    }

    @SubscribeEvent
    public static void onScreenKey(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();

        if (!(screen instanceof AbstractContainerScreen<?> container) || screen.getFocused() instanceof EditBox)
            return;

        if (!FoxsTweaksKeys.OPEN_DATA_WORKBENCH.matches(event.getKeyCode(), event.getScanCode()))
            return;

        var slot = container.hoveredSlot;
        ItemStack stack = slot != null && slot.hasItem() ? slot.getItem() : container.getMenu().getCarried();

        if (stack.isEmpty())
            stack = held(Minecraft.getInstance());

        DataWorkbenchScreen.open(stack, screen);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(FoxsTweaks.MODID)
                .then(Commands.literal("workbench")
                        .executes(ctx -> {
                            pending = held(Minecraft.getInstance());
                            return 1;
                        })
                        .then(Commands.argument("item", ResourceLocationArgument.id())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ITEM.keySet(), b))
                                .executes(ctx -> {
                                    ResourceLocation id = ResourceLocationArgument.getId(ctx, "item");

                                    if (!BuiltInRegistries.ITEM.containsKey(id)) {
                                        var player = Minecraft.getInstance().player;

                                        if (player != null)
                                            player.displayClientMessage(Component.literal("Unknown item: " + id).withStyle(ChatFormatting.RED), false);

                                        return 0;
                                    }

                                    pending = new ItemStack(BuiltInRegistries.ITEM.get(id));
                                    return 1;
                                }))));
    }

    private static ItemStack held(Minecraft mc) {
        if (mc.player == null)
            return ItemStack.EMPTY;

        ItemStack main = mc.player.getMainHandItem();
        return main.isEmpty() ? mc.player.getOffhandItem() : main;
    }
}
