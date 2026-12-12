package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.client.datawb.TradesPanel;
import dev.watdafawx.foxstweaks.datawb.DataWorkbenchNetwork;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.entity.npc.VillagerType;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Dev-only end-to-end check of the trade editor ({@code datawb/feature/Trade*}, {@code client/datawb/Trade*}). Run by
 * {@code build.bat runTradesCheck} on rig (game dir {@code run-trades/}).
 *
 * <p>Flat creative world. Opens the workbench with the real key, clicks the Trades tab and works the real widgets:
 * adds, edits, turns off, removes and restores farmer and wandering trader trades, proves each on freshly spawned
 * villagers and traders on the server, keeps drafts across source and tab switches, refuses invalid trades, survives
 * {@code /reload}, copies an enchanted item from the hand, and screenshots GUI 2/3/4 on 1920x1080. It also plays another
 * mod: two bare-lambda listings on the fletcher that swap places (and move to the front) on the reload. Writes
 * {@code foxstweaks-trades-check.txt}, then quits.
 */
public final class TradesCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static final String WORLD = "foxstweaks-trades-check";
    private static int failures;
    private static boolean worldRequested;
    private static int index;
    private static int wait = 80;
    private static int waited;
    private static CompletableFuture<Void> reload;
    private static boolean reordered;
    private static String slimeRef;
    private static String wheatRef, potatoRef, carrotRef, genericRef, genericGone;
    private static Item genericItem, genericGoneItem;
    private static List<String> rareRefs = List.of();

    private record Step(BooleanSupplier ready, Consumer<Minecraft> run) {
    }

    private static void step(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> true, run));
    }

    /** Runs once the Trades tab has the current list from the server. */
    private static void loaded(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen && TradesPanel.current != null
                && !TradesPanel.current.devBusy(), run));
    }

    /** Another mod's trades: nothing in the objects tells them apart, and their order changes on the reload. */
    private static void otherMod(VillagerTradesEvent event) {
        if (event.getType() != VillagerProfession.FLETCHER)
            return;

        VillagerTrades.ItemListing sponge = (trader, random) -> new MerchantOffer(new ItemCost(Items.SPONGE, 3),
                new ItemStack(Items.EMERALD), 5, 1, 0.05F);
        VillagerTrades.ItemListing slime = (trader, random) -> new MerchantOffer(new ItemCost(Items.SLIME_BALL, 4),
                new ItemStack(Items.EMERALD), 5, 1, 0.05F);
        var list = event.getTrades().get(1);

        if (reordered) {
            list.add(0, sponge);
            list.add(0, slime);
        }
        else {
            list.add(sponge);
            list.add(slime);
        }
    }

    public static void install() {
        // These checks drive the game's GUI scale; the workbench's own default is Auto.
        dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs.setGuiScale(0);
        clean();
        NeoForge.EVENT_BUS.addListener(TradesCheck::otherMod);
        DataWorkbenchPrefs.setGuiScale(0);
        Minecraft.getInstance().getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);

        step(mc -> {
            mc.getWindow().setWindowed(1920, 1080);
            DataWorkbenchScreen.devHover(0, 0);
            mc.options.guiScale().set(3);
            mc.resizeDisplay();
            serverDo(mc, p -> p.setGameMode(GameType.CREATIVE));
        });
        step(mc -> press(FoxsTweaksKeys.OPEN_DATA_WORKBENCH));
        step(TradesCheck::tradesTab);
        opening();
        farmerAdd();
        farmerEditDisableRemove();
        wanderer();
        refusals();
        heldItem();
        modded();
        reloadSteps();
        layout();
        restoreAll();
        step(TradesCheck::finish);
        NeoForge.EVENT_BUS.addListener(TradesCheck::onTick);
    }

    // ---- steps ----

    /** The workbench may reopen on the tab used last, where the Trades button is inactive. */
    private static void tradesTab(Minecraft mc) {
        if (((Button) widget("Trades", 0)).active)
            click(mc, "Trades");
    }

    private static void opening() {
        loaded(mc -> {
            var panel = panel();
            check("Trades tab opens on the farmer's novice list", panel.devPoolId().equals("minecraft:farmer/1"), panel.devPoolId());
            check("no file before any change", !Files.exists(file()), "file exists");
            List<JsonObject> rows = rows();
            check("farmer novice lists 5 vanilla offers", rows.size() == 5, rows.toString());
            check("all of them original", rows.stream().allMatch(r -> str(r, "state").equals("original")), rows.toString());
            wheatRef = refWith(rows, "a", "minecraft:wheat");
            potatoRef = refWith(rows, "a", "minecraft:potato");
            carrotRef = refWith(rows, "a", "minecraft:carrot");
            check("wheat, potato and carrot offers found", wheatRef != null && potatoRef != null && carrotRef != null, rows.toString());
            check("keys are made of content, not object ids", rows.stream().noneMatch(r -> str(r, "ref").contains("@")), rows.toString());
            check("a villager offers wheat for emeralds", offers(mc, VillagerProfession.FARMER, 1).stream()
                    .anyMatch(o -> o.getBaseCostA().is(Items.WHEAT) && o.getBaseCostA().getCount() == 20), "none");
            check("sources list the wandering trader and farmer", panel.devSourcePoint("wanderer") != null
                    && panel.devSourcePoint("minecraft:farmer") != null, "missing");
            panel.devSourcePoint("minecraft:farmer");
            box("Search trade sources").setValue("libr");
            check("search narrows the sources", panel.devSourcePoint("minecraft:librarian") != null
                    && panel.devSourcePoint("minecraft:farmer") == null, "not filtered");
            box("Search trade sources").setValue("");
        });
    }

    private static void farmerAdd() {
        loaded(mc -> click(mc, "+ New trade"));
        loaded(mc -> {
            set("Trade Cost 1 item", "minecraft:dirt");
            set("Trade Cost 1 count", "3");
            set("Trade Result item", "golden apple");
            set("Trade Result count", "2");
            set("Trade max uses", "7");
            set("Trade villager xp", "5");
            set("Trade price multiplier", "0.1");
            check("typing makes a draft", panel().devHasDraft("new"), "no draft");
            clickSource(mc, "minecraft:librarian");
        });
        loaded(mc -> {
            check("source switch shows another list", panel().devPoolId().equals("minecraft:librarian/1"), panel().devPoolId());
            clickSource(mc, "minecraft:farmer");
        });
        loaded(mc -> {
            check("draft survives switching source", "minecraft:dirt".equals(box("Trade Cost 1 item").getValue())
                    && "golden apple".equals(box("Trade Result item").getValue()), "gone");
            click(mc, "Inspect", 1);
        });
        step(TradesCheck::tradesTab);
        loaded(mc -> {
            check("draft survives switching tab", "3".equals(box("Trade Cost 1 count").getValue())
                    && "golden apple".equals(box("Trade Result item").getValue()), "gone");
            shot("trades-1-draft");
            click(mc, "Save");
        });
        loaded(mc -> {
            check("save says villagers keep old offers", status(mc).contains("keep them"), status(mc));
            check("the file exists", read().contains("minecraft:golden_apple"), read());
            check("the draft is gone after saving", !panel().devHasDraft("new"), "still there");
            check("the new trade is selected and marked added", panel().devSelected().startsWith("n:")
                    && str(row(panel().devSelected()), "state").equals("added"), panel().devSelected());
            check("new villagers offer dirt for golden apples", offers(mc, VillagerProfession.FARMER, 1).stream()
                    .anyMatch(o -> o.getBaseCostA().is(Items.DIRT) && o.getBaseCostA().getCount() == 3 && o.getResult().is(Items.GOLDEN_APPLE)
                            && o.getResult().getCount() == 2 && o.getMaxUses() == 7 && o.getXp() == 5
                            && Math.abs(o.getPriceMultiplier() - 0.1F) < 1e-6), "not offered");
            // Edit the added trade.
            set("Trade Result count", "4");
            click(mc, "Save");
        });
        loaded(mc -> {
            var seen = offers(mc, VillagerProfession.FARMER, 1);
            check("editing an added trade applies", seen.stream().anyMatch(o -> o.getResult().is(Items.GOLDEN_APPLE) && o.getResult().getCount() == 4)
                    && seen.stream().noneMatch(o -> o.getResult().is(Items.GOLDEN_APPLE) && o.getResult().getCount() == 2), "old or missing");
            shot("trades-2-added");
        });
    }

    private static void farmerEditDisableRemove() {
        loaded(mc -> clickOffer(mc, wheatRef));
        loaded(mc -> {
            check("editor shows the original", "20".equals(box("Trade Cost 1 count").getValue()), box("Trade Cost 1 count").getValue());
            set("Trade Cost 1 count", "5");
            click(mc, "Save");
        });
        loaded(mc -> {
            check("edited built-in is marked changed", str(row(wheatRef), "state").equals("changed"), String.valueOf(row(wheatRef)));
            var seen = offers(mc, VillagerProfession.FARMER, 1);
            check("villagers ask 5 wheat now", seen.stream().anyMatch(o -> o.getBaseCostA().is(Items.WHEAT) && o.getBaseCostA().getCount() == 5), "no");
            check("and never 20", seen.stream().noneMatch(o -> o.getBaseCostA().is(Items.WHEAT) && o.getBaseCostA().getCount() == 20), "still");
            clickOffer(mc, potatoRef);
        });
        loaded(mc -> click(mc, "Disable"));
        loaded(mc -> {
            check("turned off trade stays listed as off", str(row(potatoRef), "state").equals("off"), String.valueOf(row(potatoRef)));
            check("villagers stop offering potatoes", lacks(mc, Items.POTATO), "still offered");
            check("other offers are untouched", offers(mc, VillagerProfession.FARMER, 1).stream().anyMatch(o -> o.getBaseCostA().is(Items.CARROT)), "lost");
            shot("trades-3-off");
            click(mc, "Enable");
        });
        loaded(mc -> {
            check("enabled again", str(row(potatoRef), "state").equals("original") && !lacks(mc, Items.POTATO), String.valueOf(row(potatoRef)));
            clickOffer(mc, carrotRef);
        });
        loaded(mc -> click(mc, "Remove"));
        loaded(mc -> {
            check("removed trade is listed as removed", str(row(carrotRef), "state").equals("removed"), String.valueOf(row(carrotRef)));
            check("villagers stop offering carrots", lacks(mc, Items.CARROT), "still offered");
            clickOffer(mc, carrotRef);
        });
        loaded(mc -> {
            shot("trades-4-removed");
            click(mc, "Restore original");
        });
        loaded(mc -> {
            check("restore brings carrots back", !lacks(mc, Items.CARROT) && str(row(carrotRef), "state").equals("original"), "no");
            clickOffer(mc, carrotRef);
        });
        // Removed again, to be carried through the reload.
        loaded(mc -> click(mc, "Remove"));
        loaded(mc -> check("carrot removed for the reload", lacks(mc, Items.CARROT), "still offered"));
    }

    private static void wanderer() {
        loaded(mc -> clickSource(mc, "wanderer"));
        loaded(mc -> {
            List<JsonObject> rows = rows();
            check("wandering trader common list", panel().devPoolId().equals("wanderer/generic") && rows.size() > 20, panel().devPoolId() + " " + rows.size());
            // Two ordinary one-off offers: an item only one row gives, with no data.
            List<JsonObject> plain = rows.stream().filter(r -> !r.has("random") || !r.get("random").getAsBoolean())
                    .filter(r -> r.has("out") && !str(r.getAsJsonObject("out"), "item").contains("["))
                    .filter(r -> rows.stream().filter(o -> o.has("out") && str(o.getAsJsonObject("out"), "item")
                            .equals(str(r.getAsJsonObject("out"), "item"))).count() == 1).toList();
            genericRef = str(plain.get(0), "ref");
            genericItem = item(plain.get(0));
            genericGone = str(plain.get(1), "ref");
            genericGoneItem = item(plain.get(1));
            clickOffer(mc, genericRef);
        });
        loaded(mc -> {
            set("Trade Cost 1 count", "37");
            click(mc, "Save");
        });
        loaded(mc -> {
            check("wandering trader: edited price on fresh traders", traders(mc).stream()
                    .anyMatch(o -> o.getResult().is(genericItem) && o.getBaseCostA().getCount() == 37), genericItem.toString());
            check("and only that price", traders(mc).stream().noneMatch(o -> o.getResult().is(genericItem) && o.getBaseCostA().getCount() != 37), "old price");
            clickOffer(mc, genericGone);
        });
        loaded(mc -> click(mc, "Remove"));
        loaded(mc -> {
            check("wandering trader: removed offer is gone", traders(mc).stream().noneMatch(o -> o.getResult().is(genericGoneItem)), genericGoneItem.toString());
            click(mc, "Rare");
        });
        loaded(mc -> {
            check("rare list", panel().devPoolId().equals("wanderer/rare") && !rows().isEmpty(), panel().devPoolId());
            rareRefs = rows().stream().map(r -> str(r, "ref")).toList();
            click(mc, "+ New trade");
        });
        loaded(mc -> {
            set("Trade Cost 1 item", "minecraft:dirt");
            set("Trade Cost 1 count", "2");
            set("Trade Cost 2 item", "minecraft:stick");
            set("Trade Result item", "nether star");
            click(mc, "Save");
        });
        loaded(mc -> check("wandering trader: added rare trade with two costs", traders(mc).stream()
                .anyMatch(o -> o.getResult().is(Items.NETHER_STAR) && o.getCostB().is(Items.STICK) && o.getBaseCostA().is(Items.DIRT)), "not offered"));
        // Every built-in rare offer off (sent straight to the server), then ours removed: an empty table must not crash.
        step(mc -> rareRefs.forEach(ref -> send("off", "wanderer/rare", ref)));
        STEPS.add(new Step(() -> allBuiltIn("off"), mc -> {
            var seen = traders(mc);
            check("only our rare offer is left", seen.stream().anyMatch(o -> o.getResult().is(Items.NETHER_STAR)), "missing");
        }));
        loaded(mc -> {
            String mine = rows().stream().map(r -> str(r, "ref")).filter(r -> r.startsWith("n:")).findFirst().orElse("");
            clickOffer(mc, mine);
        });
        loaded(mc -> click(mc, "Delete"));
        loaded(mc -> {
            check("removing the added trade deletes it", rows().stream().noneMatch(r -> str(r, "ref").startsWith("n:")), rows().toString());
            var seen = traders(mc);
            check("an empty rare list spawns traders without it", !seen.isEmpty() && seen.stream().noneMatch(o -> o.getResult().is(Items.NETHER_STAR)), "?");
            rareRefs.forEach(ref -> send("restore", "wanderer/rare", ref));
        });
        STEPS.add(new Step(() -> allBuiltIn("original"), mc -> { }));
    }

    private static boolean allBuiltIn(String state) {
        return rows().stream().filter(r -> str(r, "ref").startsWith("o:")).allMatch(r -> str(r, "state").equals(state));
    }

    private static String before = "";

    private static void refusals() {
        loaded(mc -> {
            click(mc, "Common");
        });
        loaded(mc -> clickSource(mc, "minecraft:farmer"));
        loaded(mc -> click(mc, "+ New trade"));
        loaded(mc -> {
            before = read();
            set("Trade Result item", "minecraft:diamond");
            set("Trade Result count", "65");
            click(mc, "Save");
        });
        loaded(mc -> {
            check("over-stacked result is refused with a reason", status(mc).contains("only stacks to 64"), status(mc));
            check("nothing was written", read().equals(before), "file changed");
            check("the draft is kept", panel().devHasDraft("new"), "lost");
            shot("trades-5-refused");
            set("Trade Result count", "1");
            set("Trade Result item", "minecraft:not_an_item");
            click(mc, "Save");
        });
        loaded(mc -> {
            check("unknown item is refused", status(mc).startsWith("Result:") && read().equals(before), status(mc));
            set("Trade Result item", "minecraft:diamond");
            set("Trade max uses", "0");
            click(mc, "Save");
        });
        loaded(mc -> {
            check("zero uses is refused", status(mc).contains("Max uses") && read().equals(before), status(mc));
            click(mc, "Discard draft");
        });
        step(mc -> check("discard drops the draft", !panel().devHasDraft("new") && panel().devSelected().isEmpty(), panel().devSelected()));
    }

    private static void heldItem() {
        step(mc -> serverDo(mc, p -> {
            ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.enchant(p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 5);
            sword.set(DataComponents.CUSTOM_NAME, Component.literal("Fox Fang"));
            p.setItemInHand(InteractionHand.MAIN_HAND, sword);
        }));
        STEPS.add(new Step(() -> Minecraft.getInstance().player.getMainHandItem().is(Items.DIAMOND_SWORD), mc -> { }));
        loaded(mc -> clickSource(mc, "minecraft:weaponsmith"));
        loaded(mc -> click(mc, "+ New trade"));
        loaded(mc -> click(mc, "Held", 3));
        loaded(mc -> {
            check("Held copies the item with its data", box("Trade Result item").getValue().contains("minecraft:enchantments"),
                    box("Trade Result item").getValue());
            shot("trades-6-held");
            click(mc, "Save");
        });
        loaded(mc -> {
            var seen = offers(mc, VillagerProfession.WEAPONSMITH, 1);
            check("villagers sell the named, enchanted sword", seen.stream().anyMatch(o -> o.getResult().is(Items.DIAMOND_SWORD)
                    && o.getResult().getHoverName().getString().equals("Fox Fang") && o.getResult().isEnchanted()), "not offered");
        });
    }

    private static void modded() {
        loaded(mc -> clickSource(mc, "minecraft:fletcher"));
        loaded(mc -> {
            slimeRef = refWith(rows(), "a", "minecraft:slime_ball");
            String sponge = refWith(rows(), "a", "minecraft:sponge");
            check("another mod's two lambda listings have their own keys", slimeRef != null && sponge != null
                    && !slimeRef.replaceAll("#\\d+$", "").equals(sponge.replaceAll("#\\d+$", "")), slimeRef + " / " + sponge);
            clickOffer(mc, slimeRef);
        });
        loaded(mc -> click(mc, "Remove"));
        loaded(mc -> {
            var seen = offers(mc, VillagerProfession.FLETCHER, 1);
            check("removing one leaves the other mod's other listing", seen.stream().noneMatch(o -> o.getBaseCostA().is(Items.SLIME_BALL))
                    && seen.stream().anyMatch(o -> o.getBaseCostA().is(Items.SPONGE)), "wrong one");
        });
    }

    private static void reloadSteps() {
        step(mc -> {
            before = read();
            reordered = true;
            var server = mc.getSingleplayerServer();
            reload = server.submit(() -> server.reloadResources(server.getPackRepository().getSelectedIds())).thenCompose(f -> f);
        });
        STEPS.add(new Step(() -> reload.isDone(), mc -> {
            check("reload finished", !reload.isCompletedExceptionally(), "failed");
            check("the file is unchanged by a reload", read().equals(before), "changed");
            var seen = offers(mc, VillagerProfession.FARMER, 1);
            check("after reload: edited wheat price", seen.stream().anyMatch(o -> o.getBaseCostA().is(Items.WHEAT) && o.getBaseCostA().getCount() == 5)
                    && seen.stream().noneMatch(o -> o.getBaseCostA().is(Items.WHEAT) && o.getBaseCostA().getCount() == 20), "no");
            check("after reload: added trade", seen.stream().anyMatch(o -> o.getResult().is(Items.GOLDEN_APPLE) && o.getResult().getCount() == 4), "no");
            check("after reload: carrot still removed", seen.stream().noneMatch(o -> o.getBaseCostA().is(Items.CARROT)), "back");
            var fletcher = offers(mc, VillagerProfession.FLETCHER, 1);
            check("after reload with the list reordered: the same listing is still removed", fletcher.stream()
                    .noneMatch(o -> o.getBaseCostA().is(Items.SLIME_BALL)) && fletcher.stream().anyMatch(o -> o.getBaseCostA().is(Items.SPONGE)), "wrong one");
            var wandering = traders(mc);
            check("after reload: trader price and removal", wandering.stream().anyMatch(o -> o.getResult().is(genericItem) && o.getBaseCostA().getCount() == 37)
                    && wandering.stream().noneMatch(o -> o.getResult().is(genericGoneItem)), "no");
        }));
        step(mc -> press(FoxsTweaksKeys.OPEN_DATA_WORKBENCH));
        step(TradesCheck::tradesTab);
        loaded(mc -> {
            check("after reload: the editor finds the same trades again", str(row(wheatRef), "state").equals("changed")
                    && str(row(carrotRef), "state").equals("removed")
                    && rows().stream().noneMatch(r -> str(r, "state").equals("orphan")), rows().toString());
        });
    }

    private static void layout() {
        loaded(mc -> clickSource(mc, "minecraft:librarian"));
        loaded(mc -> {
            String book = rows().stream().filter(r -> r.has("random") && r.get("random").getAsBoolean()).map(r -> str(r, "ref")).findFirst().orElse(null);
            check("the enchanted book offer is marked random", book != null, rows().toString());
            clickOffer(mc, book);
        });
        for (int gui : new int[]{2, 3, 4}) {
            step(mc -> {
                mc.options.guiScale().set(gui);
                mc.resizeDisplay();
            });
            loaded(mc -> {
                check("layout fits at GUI " + gui + " (" + mc.screen.width + "x" + mc.screen.height + ")", panel().devFits(), "widgets outside");
                DataWorkbenchScreen.devHover(0, 0);
            });
            step(mc -> shot("trades-gui" + gui + "-editor"));
            step(mc -> {
                var point = panel().devOfferPoint(panel().devSelected());
                DataWorkbenchScreen.devHover(point[0], point[1]);
            });
            step(mc -> shot("trades-gui" + gui + "-tooltip"));
            step(mc -> DataWorkbenchScreen.devHover(0, 0));
        }
        step(mc -> {
            mc.options.guiScale().set(3);
            mc.resizeDisplay();
        });
        loaded(mc -> clickSource(mc, "minecraft:cartographer"));
        loaded(mc -> click(mc, "2"));
        loaded(mc -> {
            String map = rows().stream().filter(r -> r.has("map")).map(r -> str(r, "ref")).findFirst().orElse(null);
            check("cartographer's explorer map is listed without searching the world", map != null, rows().toString());

            if (map != null)
                clickOffer(mc, map);
        });
        loaded(mc -> {
            check("an explorer map cannot be edited", widget("Save", 0) == null && widget("Disable", 0) != null, "editable");
            shot("trades-7-map");
            click(mc, "1");
        });
    }

    private static void restoreAll() {
        loaded(mc -> clickSource(mc, "minecraft:fletcher"));
        loaded(mc -> clickOffer(mc, slimeRef));
        loaded(mc -> click(mc, "Restore original"));
        loaded(mc -> clickSource(mc, "minecraft:farmer"));
        loaded(mc -> clickOffer(mc, wheatRef));
        loaded(mc -> click(mc, "Restore"));
        loaded(mc -> clickOffer(mc, carrotRef));
        loaded(mc -> click(mc, "Restore original"));
        loaded(mc -> {
            String mine = rows().stream().map(r -> str(r, "ref")).filter(r -> r.startsWith("n:")).findFirst().orElse("");
            clickOffer(mc, mine);
        });
        loaded(mc -> click(mc, "Delete"));
        loaded(mc -> clickSource(mc, "wanderer"));
        loaded(mc -> clickOffer(mc, genericRef));
        loaded(mc -> click(mc, "Restore"));
        loaded(mc -> clickOffer(mc, genericGone));
        loaded(mc -> click(mc, "Restore original"));
        loaded(mc -> clickSource(mc, "minecraft:weaponsmith"));
        loaded(mc -> {
            String mine = rows().stream().map(r -> str(r, "ref")).filter(r -> r.startsWith("n:")).findFirst().orElse("");
            clickOffer(mc, mine);
        });
        loaded(mc -> click(mc, "Delete"));
        loaded(mc -> {
            check("removing every change deletes the file", !Files.exists(file()), read());
            var seen = offers(mc, VillagerProfession.FARMER, 1);
            check("villagers trade as before", seen.stream().anyMatch(o -> o.getBaseCostA().is(Items.WHEAT) && o.getBaseCostA().getCount() == 20)
                    && seen.stream().anyMatch(o -> o.getBaseCostA().is(Items.CARROT))
                    && seen.stream().noneMatch(o -> o.getResult().is(Items.GOLDEN_APPLE)), "changed");
            check("traders trade as before", traders(mc).stream().anyMatch(o -> o.getResult().is(genericGoneItem))
                    && traders(mc).stream().noneMatch(o -> o.getBaseCostA().getCount() == 37), "changed");
        });
    }

    // ---- server proofs ----

    private static <T> T server(Minecraft mc, Function<ServerPlayer, T> action) {
        var server = mc.getSingleplayerServer();

        try {
            return server.submit(() -> action.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void serverDo(Minecraft mc, Consumer<ServerPlayer> action) {
        server(mc, p -> {
            action.accept(p);
            return null;
        });
    }

    private static List<MerchantOffer> spawn(ServerPlayer p, int count, Supplier make) {
        List<MerchantOffer> out = new ArrayList<>();

        for (int i = 0; i < count; i++) {
            AbstractVillager v = make.get(p);
            v.moveTo(p.getX() + 3, p.getY(), p.getZ());
            p.serverLevel().addFreshEntity(v);
            out.addAll(v.getOffers());
            v.discard();
        }

        return out;
    }

    private interface Supplier {
        AbstractVillager get(ServerPlayer p);
    }

    /** The offers of 80 freshly spawned villagers of that level (each picks 2 of the list at random). */
    private static List<MerchantOffer> offers(Minecraft mc, VillagerProfession profession, int level) {
        return server(mc, p -> spawn(p, 80, q -> {
            Villager v = EntityType.VILLAGER.create(q.serverLevel());
            v.setVillagerData(new VillagerData(VillagerType.PLAINS, profession, level));
            return v;
        }));
    }

    /** The offers of 400 freshly spawned wandering traders. */
    private static List<MerchantOffer> traders(Minecraft mc) {
        return server(mc, p -> spawn(p, 400, q -> {
            WanderingTrader t = EntityType.WANDERING_TRADER.create(q.serverLevel());
            return t;
        }));
    }

    private static boolean lacks(Minecraft mc, Item cost) {
        return offers(mc, VillagerProfession.FARMER, 1).stream().noneMatch(o -> o.getBaseCostA().is(cost));
    }

    private static void send(String action, String pool, String ref) {
        JsonObject body = new JsonObject();
        body.addProperty("feature", "trades");
        body.addProperty("action", action);
        body.addProperty("pool", pool);
        body.addProperty("ref", ref);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.FEATURE, ItemStack.EMPTY, body.toString()));
    }

    // ---- client helpers ----

    private static TradesPanel panel() {
        return TradesPanel.current;
    }

    private static DataWorkbenchScreen wb() {
        if (!(Minecraft.getInstance().screen instanceof DataWorkbenchScreen s))
            throw new IllegalStateException("workbench not open: " + Minecraft.getInstance().screen);

        return s;
    }

    private static String status(Minecraft mc) {
        return wb().devStatus();
    }

    private static List<JsonObject> rows() {
        List<JsonObject> out = new ArrayList<>();
        panel().devPool().getAsJsonArray("rows").forEach(e -> out.add(e.getAsJsonObject()));
        return out;
    }

    private static JsonObject row(String ref) {
        return rows().stream().filter(r -> str(r, "ref").equals(ref)).findFirst().orElse(null);
    }

    private static String refWith(List<JsonObject> rows, String side, String item) {
        Predicate<JsonObject> match = r -> r.has(side) && str(r.getAsJsonObject(side), "item").equals(item);
        return rows.stream().filter(match).map(r -> str(r, "ref")).findFirst().orElse(null);
    }

    private static Item item(JsonObject row) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM
                .get(net.minecraft.resources.ResourceLocation.parse(str(row.getAsJsonObject("out"), "item")));
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static EditBox box(String label) {
        var box = wb().devBox(label);

        if (box == null)
            throw new IllegalStateException("no box " + label);

        return box;
    }

    private static void set(String label, String value) {
        box(label).setValue(value);
    }

    private static Object widget(String label, int nth) {
        int seen = 0;

        for (var child : wb().children())
            if (child instanceof Button b && b.getMessage().getString().equals(label) && seen++ == nth)
                return b;

        return null;
    }

    private static void click(Minecraft mc, String label) {
        click(mc, label, 0);
    }

    private static void click(Minecraft mc, String label, int nth) {
        var b = (Button) widget(label, nth);

        if (b == null || !b.active)
            throw new IllegalStateException("no clickable button " + label);

        clickAt(mc, b.getX() + b.getWidth() / 2, b.getY() + b.getHeight() / 2);
    }

    private static void clickAt(Minecraft mc, int x, int y) {
        var screen = mc.screen;
        screen.mouseClicked(x, y, 0);
        screen.mouseReleased(x, y, 0);
    }

    private static void clickSource(Minecraft mc, String id) {
        var point = panel().devSourcePoint(id);

        if (point == null)
            throw new IllegalStateException("no source " + id);

        clickAt(mc, point[0], point[1]);
    }

    private static void clickOffer(Minecraft mc, String ref) {
        var point = panel().devOfferPoint(ref);

        if (point == null)
            throw new IllegalStateException("no offer " + ref);

        clickAt(mc, point[0], point[1]);
        check("offer selected", panel().devSelected().equals(ref), panel().devSelected() + " != " + ref);
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("foxstweaks-trades.json");
    }

    private static String read() {
        try {
            return Files.readString(file(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void clean() {
        try {
            Files.deleteIfExists(file());
        } catch (IOException ignored) {
        }
    }

    private static void press(KeyMapping key) {
        var mc = Minecraft.getInstance();

        if (mc.screen != null)
            mc.setScreen(null);

        InputConstants.Key k = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F9);

        for (KeyMapping other : mc.options.keyMappings)
            if (other != key && other.getKey().equals(k))
                other.setKey(InputConstants.UNKNOWN);

        key.setKey(k);
        KeyMapping.resetMapping();
        KeyMapping.click(k);
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void finish(Minecraft mc) {
        DataWorkbenchScreen.devHover(-1, -1);
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        clean();

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-trades-check.txt"), REPORT);
        } catch (IOException ex) {
            LOG.error("Trades check report", ex);
        }

        mc.stop();
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);

        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }

        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size() || --wait > 0)
            return;

        Step step = STEPS.get(index);

        if (!step.ready().getAsBoolean() && ++waited < 600)
            return;

        boolean timedOut = waited >= 600;
        waited = 0;
        wait = 10;
        index++;

        try {
            if (timedOut)
                throw new IllegalStateException("timed out, screen " + mc.screen);

            step.run().accept(mc);
        } catch (Throwable t) {
            check("step " + index + " no exception", false, t.toString());
            LOG.error("Trades check crashed", t);
            shot("trades-crash");
            index = STEPS.size();
            finish(mc);
        }
    }

    private static void check(String name, boolean ok, String why) {
        if (!ok)
            failures++;

        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : ": " + why));
    }

    private static void log(String s) {
        REPORT.add(s);
        LOG.info("Trades check: {}", s);
    }

    private static void createWorld(Minecraft mc) {
        Path save = mc.gameDirectory.toPath().resolve("saves").resolve(WORLD);

        if (Files.exists(save)) {
            try (var walk = Files.walk(save)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            } catch (IOException ignored) {
            }
        }

        var settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private TradesCheck() {
    }
}
