package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.datawb.LootPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only end-to-end check of the Data Workbench's Loot tab ({@code datawb/feature/Loot*}, {@code client/datawb/Loot*}).
 * Run by {@code build.bat runLootCheck} on rig (game dir {@code run-loot/}; KubeJS + Rhino + Architectury in its mods/
 * cover the default output). It drives the real screen: edits a chest and an entity table and proves the file, the
 * loaded table and what a real chest and a killed zombie give; undoes; has bad tables refused; replaces a foreign file
 * and puts it back; checks the block jump, the preview, the drop filter and the layout at GUI 2/3/4. Writes
 * {@code foxstweaks-loot-check.txt} and screenshots, then quits.
 */
public final class LootCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String WORLD = "foxstweaks-loot-check";
    private static final String DUNGEON = "minecraft:chests/simple_dungeon";
    private static final String IGLOO = "minecraft:chests/igloo_chest";
    /** Also in vanilla's trade_rebalance pack, which a reload enables in this world, above our output. */
    private static final String SHADOWED = "minecraft:chests/desert_pyramid";
    private static final String ZOMBIE = "minecraft:entities/zombie";
    private static final String HORSE = "minecraft:entities/zombie_horse";
    private static final String ORE = "minecraft:blocks/diamond_ore";
    private static final String FOREIGN = "{\"type\":\"minecraft:chest\",\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\"}]}]}";
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int index;
    private static int wait = 80;
    private static int waited;
    private static boolean kubejs;
    private static JsonObject zombieBefore;
    private static BlockPos chest;
    private static int addedPool;

    private record Step(BooleanSupplier ready, Consumer<Minecraft> run) {
    }

    private static void step(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> true, run));
    }

    private static void when(BooleanSupplier ready, Consumer<Minecraft> run) {
        STEPS.add(new Step(ready, run));
    }

    /** Runs once the Loot panel has no answer outstanding. */
    private static void idle(Consumer<Minecraft> run) {
        when(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen && panel() != null && !panel().devBusy(), run);
    }

    private static LootPanel panel() {
        return LootPanel.devCurrent();
    }

    private static DataWorkbenchScreen screen() {
        if (!(Minecraft.getInstance().screen instanceof DataWorkbenchScreen s))
            throw new IllegalStateException("workbench not open: " + Minecraft.getInstance().screen);
        return s;
    }

    private static void clickAt(int x, int y) {
        screen().mouseClicked(x, y, 0);
        screen().mouseReleased(x, y, 0);
    }

    private static void click(String key) {
        AbstractWidget w = panel().devWidget(key);

        if (w == null) {
            panel().devReveal(key);
            w = panel().devWidget(key);
        }

        if (w == null)
            throw new IllegalStateException("no widget " + key);

        if (!w.active)
            throw new IllegalStateException("widget " + key + " is greyed out");

        clickAt(w.getX() + w.getWidth() / 2, w.getY() + w.getHeight() / 2);
    }

    private static void type(String key, String value) {
        if (!panel().devReveal(key))
            throw new IllegalStateException("no box " + key);

        AbstractWidget w = panel().devWidget(key);
        screen().setFocused(w);
        w.setFocused(true);

        if (w instanceof EditBox box)
            box.setValue(value);
        else if (w instanceof MultiLineEditBox box)
            box.setValue(value);
    }

    private static void pickRow(String id) {
        int[] at = panel().devRowPoint(id);

        if (at == null)
            throw new IllegalStateException(id + " is not listed: " + panel().devRows().stream().limit(8).toList());

        clickAt(at[0], at[1]);
    }

    private static JsonArray pools() {
        return panel().devTable().getAsJsonArray("pools");
    }

    private static <T> T server(Function<ServerPlayer, T> action) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();

        try {
            return server.submit(() -> action.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResourceKey<LootTable> key(String id) {
        return ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse(id));
    }

    /** The loaded server table as JSON text. */
    private static String live(String id) {
        return server(p -> {
            var reg = p.server.reloadableRegistries();
            var ops = reg.get().createSerializationContext(JsonOps.INSTANCE);
            return LootTable.DIRECT_CODEC.encodeStart(ops, reg.getLootTable(key(id))).getOrThrow().toString();
        });
    }

    private static Path file(String id) {
        var rl = ResourceLocation.parse(id);
        var game = Minecraft.getInstance().gameDirectory.toPath();
        var data = kubejs ? game.resolve("kubejs/data") : game.resolve("saves/" + WORLD + "/datapacks/foxstweaks-workbench/data");
        return data.resolve(rl.getNamespace()).resolve("loot_table").resolve(rl.getPath() + ".json");
    }

    private static String text(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static JsonObject json(Path p) {
        String s = text(p);
        return s == null ? null : JsonParser.parseString(s).getAsJsonObject();
    }

    private static int count(ServerPlayer p, List<ItemStack> stacks, net.minecraft.world.item.Item item) {
        return stacks.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    /** Kills a fresh zombie with the player's hand and returns what it dropped. */
    private static List<ItemStack> killZombie() {
        return server(p -> {
            var level = p.serverLevel();
            BlockPos at = p.blockPosition().offset(0, 0, 8);
            var around = new AABB(at).inflate(4);
            level.getEntitiesOfClass(ItemEntity.class, around).forEach(e -> e.discard());
            Zombie zombie = EntityType.ZOMBIE.create(level);
            zombie.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
            level.addFreshEntity(zombie);
            zombie.hurt(level.damageSources().playerAttack(p), 1000);
            List<ItemStack> out = level.getEntitiesOfClass(ItemEntity.class, around).stream().map(e -> e.getItem().copy()).toList();
            level.getEntitiesOfClass(ItemEntity.class, around).forEach(e -> e.discard());
            return out;
        });
    }

    /** Fills a real chest from the table and returns its contents. */
    private static List<ItemStack> openChest(String id) {
        return server(p -> {
            var level = p.serverLevel();
            level.setBlockAndUpdate(chest, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            var be = (ChestBlockEntity) level.getBlockEntity(chest);
            be.setLootTable(key(id), 0L);
            be.unpackLootTable(p);
            List<ItemStack> out = new ArrayList<>();

            for (int i = 0; i < be.getContainerSize(); i++)
                if (!be.getItem(i).isEmpty())
                    out.add(be.getItem(i).copy());

            be.clearContent();
            return out;
        });
    }

    private static JsonObject previewRow(String item) {
        for (JsonElement e : panel().devPreview().getAsJsonArray("items"))
            if (e.getAsJsonObject().get("item").getAsString().equals(item))
                return e.getAsJsonObject();

        return null;
    }

    private static void open(ItemStack stack) {
        DataWorkbenchScreen.open(stack, null);

        for (var child : screen().children())
            if (child instanceof Button b && b.getMessage().getString().equals("Loot")) {
                if (b.active)
                    clickAt(b.getX() + 3, b.getY() + 3);

                return;
            }

        throw new IllegalStateException("no Loot tab button");
    }

    public static void install() {
        // These checks drive the game's GUI scale; the workbench's own default is Auto.
        dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs.setGuiScale(0);
        kubejs = ModList.get().isLoaded("kubejs");
        cleanFiles(Minecraft.getInstance());
        DataWorkbenchPrefs.setGuiScale(0);
        Minecraft.getInstance().getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);

        step(mc -> {
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }

            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            server(p -> {
                p.setGameMode(GameType.CREATIVE);
                p.serverLevel().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, p.server);
                chest = p.blockPosition().offset(2, 0, 0);
                return true;
            });
        });
        step(mc -> open(ItemStack.EMPTY));
        idle(mc -> {
            check("the list has every table", panel().devTotal() > 500 && panel().devRows().size() == 100, "total " + panel().devTotal());
            shot("loot-empty");
            type("search", "block of diamond");
        });
        idle(mc -> {
            check("search finds a block by its name", panel().devRows().contains("minecraft:blocks/diamond_block"), panel().devRows().toString());
            type("search", "simple dungeon");
        });
        idle(mc -> {
            check("search finds the chest table", panel().devRows().contains(DUNGEON), panel().devRows().toString());
            pickRow(DUNGEON);
        });

        // ---- chest: a new pool, typed with suggestions ----
        idle(mc -> {
            check("chest table opens", panel().devTable() != null && pools().size() == 3 && !panel().devOurs(), String.valueOf(panel().devTable()));
            click("addPool");
        });
        step(mc -> type("e3.0.name", "diam"));
        step(mc -> {
            shot("loot-suggest");
            int[] at = panel().devHintPoint("minecraft:diamond");
            check("suggestions offer the diamond", at != null, "no such line");
            if (at != null)
                clickAt(at[0], at[1]);
        });
        step(mc -> {
            var entry = pools().get(3).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
            check("picking a suggestion fills the box", "minecraft:diamond".equals(entry.get("name").getAsString()), entry.toString());
            type("e3.0.min", "2");
            type("e3.0.max", "3");
        });
        step(mc -> {
            var entry = pools().get(3).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
            check("min and max write a set_count", entry.toString().contains("minecraft:set_count") && entry.toString().contains("minecraft:uniform"), entry.toString());
            click("view.preview");
        });
        idle(mc -> {
            var row = previewRow("minecraft:diamond");
            check("preview: diamonds every roll", row != null && row.get("chance").getAsDouble() == 1.0, String.valueOf(row));
            check("preview: 2 to 3 on average", row != null && row.get("avg").getAsDouble() > 2.3 && row.get("avg").getAsDouble() < 2.7, String.valueOf(row));
            check("preview wrote nothing", !Files.exists(file(DUNGEON)), "file exists");
            shot("loot-preview");
        });
        step(mc -> click("view.form"));
        step(mc -> click("save"));
        when(() -> panel().devOurs() && !panel().devBusy(), mc -> {
            var f = json(file(DUNGEON));
            check("file written with our mark", f != null && f.has("foxstweaks_workbench") && f.getAsJsonArray("pools").size() == 4, String.valueOf(f));
            check("the loaded table has the diamonds", live(DUNGEON).contains("minecraft:diamond\""), live(DUNGEON));
            boolean all = true;
            String seen = "";

            for (int i = 0; i < 5; i++) {
                var got = openChest(DUNGEON);
                int diamonds = server(p -> count(p, got, Items.DIAMOND));
                all &= diamonds >= 2 && diamonds <= 3;
                seen += diamonds + " ";
            }

            check("real chests hold 2-3 diamonds", all, seen);
            shot("loot-saved");
            type("search", "");
            click("cat");
            click("cat");
            click("cat");
            click("cat");
            click("cat");
        });
        idle(mc -> check("Edited lists the chest", panel().devRows().equals(List.of(DUNGEON)), panel().devRows().toString()));
        step(mc -> {
            click("cat");
            open(new ItemStack(Items.DIAMOND));
        });
        idle(mc -> click("drops"));
        idle(mc -> {
            check("drop filter: the edited chest and the ore", panel().devRows().contains(DUNGEON) && panel().devRows().contains(ORE),
                    panel().devRows().stream().limit(20).toList() + " of " + panel().devTotal());
            check("drop filter leaves others out", !panel().devRows().contains(ZOMBIE), "zombie listed");
            shot("loot-drops");
        });
        step(mc -> click("drops"));
        idle(mc -> type("search", "zombie"));

        // ---- entity: keep what the form does not show ----
        idle(mc -> {
            check("search finds the zombie", !panel().devRows().isEmpty() && panel().devRows().get(0).equals(ZOMBIE), panel().devRows().toString());
            pickRow(ZOMBIE);
        });
        idle(mc -> {
            check("zombie table opens", panel().devTable() != null && pools().size() == 2, String.valueOf(panel().devTable()));
            zombieBefore = panel().devTable().deepCopy();
            shot("loot-zombie");
            type("e0.0.min", "3");
            type("e0.0.max", "3");
            type("e1.0.weight", "5");
            click("addPool");
        });
        step(mc -> type("e2.0.name", "minecraft:emerald"));
        step(mc -> {
            type("e2.0.min", "3");
            click("save");
        });
        when(() -> panel().devOurs() && !panel().devBusy(), mc -> {
            var f = json(file(ZOMBIE));
            var before = zombieBefore.getAsJsonArray("pools");
            var after = f.getAsJsonArray("pools");
            check("conditions survive the save", before.get(1).getAsJsonObject().get("conditions").equals(after.get(1).getAsJsonObject().get("conditions")),
                    after.get(1).toString());
            var flesh = after.get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
            check("the looting function survives", flesh.toString().contains("minecraft:enchanted_count_increase"), flesh.toString());
            check("the weight was written", after.get(1).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject().get("weight").getAsInt() == 5,
                    after.get(1).toString());
            check("the loaded zombie table has emeralds", live(ZOMBIE).contains("minecraft:emerald"), live(ZOMBIE));
            var drops = killZombie();
            int emeralds = server(p -> count(p, drops, Items.EMERALD)), rotten = server(p -> count(p, drops, Items.ROTTEN_FLESH));
            check("a killed zombie drops 3 emeralds", emeralds == 3, drops.toString());
            check("and 3 rotten flesh", rotten == 3, drops.toString());
        });
        // Saving reloads the datapacks, which used to leave the item column on "Loading..." for good.
        when(() -> ((DataWorkbenchScreen) Minecraft.getInstance().screen).devContextFresh(), mc -> {
            check("an item is picked", !((DataWorkbenchScreen) mc.screen).devStack().isEmpty(), "none");
            check("item column loads again after a save", ((DataWorkbenchScreen) mc.screen).devContextLoaded(), "still loading");
            shot("loot-column-after-save");
        });

        // ---- layout at every scale ----
        for (int scale = 2; scale <= 4; scale++) {
            final int gui = scale;
            step(mc -> {
                mc.options.guiScale().set(gui);
                mc.resizeDisplay();
            });
            idle(mc -> {
                check("GUI " + gui + " applied", (int) mc.getWindow().getGuiScale() == gui, "scale " + mc.getWindow().getGuiScale());
                check("GUI " + gui + " form fits", panel().devLayoutProblems().isEmpty(), panel().devLayoutProblems().toString());
                shot("loot-gui" + gui + "-form");
            });
            step(mc -> type("e2.0.name", "minecraft:iron"));
            step(mc -> shot("loot-gui" + gui + "-suggest"));
            step(mc -> {
                type("e2.0.name", "minecraft:emerald");
                click("view.json");
            });
            step(mc -> {
                check("GUI " + gui + " JSON fits", panel().devLayoutProblems().isEmpty(), panel().devLayoutProblems().toString());
                shot("loot-gui" + gui + "-json");
            });
            step(mc -> click("view.preview"));
            idle(mc -> {
                check("GUI " + gui + " preview fits", panel().devLayoutProblems().isEmpty(), panel().devLayoutProblems().toString());
                shot("loot-gui" + gui + "-preview");
            });
            step(mc -> click("view.form"));
        }

        step(mc -> {
            mc.options.guiScale().set(3);
            mc.resizeDisplay();
        });

        // ---- undo ----
        idle(mc -> click("undo"));
        when(() -> !panel().devOurs() && !panel().devBusy() && !Files.exists(file(ZOMBIE)), mc -> {
            check("undo removes the file", !Files.exists(file(ZOMBIE)), "still there");
            check("undo restores the loaded table", !live(ZOMBIE).contains("minecraft:emerald"), live(ZOMBIE));
            var drops = killZombie();
            check("zombies drop no emeralds again", server(p -> count(p, drops, Items.EMERALD)) == 0, drops.toString());
        });

        // ---- refused tables ----
        idle(mc -> click("view.json"));
        step(mc -> {
            type("json", "{\"type\":\"minecraft:entity\",\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:not_an_item\"}]}]}");
            click("save");
        });
        when(() -> screen().devStatus().startsWith("Nothing saved"), mc -> {
            check("an unknown item is refused", screen().devStatus().contains("not_an_item"), screen().devStatus());
            check("and writes no file", !Files.exists(file(ZOMBIE)), "file exists");
            shot("loot-refused");
            type("json", "{ \"pools\": [");
            click("save");
        });
        step(mc -> {
            check("broken JSON is refused", screen().devStatus().startsWith("Not valid JSON"), screen().devStatus());
            check("still no file", !Files.exists(file(ZOMBIE)), "file exists");
            pickRow(HORSE);
        });
        step(mc -> {
            check("unsaved edits are not thrown away at once", ZOMBIE.equals(panel().devSelected()), panel().devSelected());
            pickRow(HORSE);
        });
        idle(mc -> {
            check("a second click switches", HORSE.equals(panel().devSelected()), panel().devSelected());
            pickRow(ZOMBIE);
        });

        // ---- clear ----
        idle(mc -> {
            click("view.form");
            click("clear");
        });
        step(mc -> click("save"));
        when(() -> panel().devOurs() && !panel().devBusy(), mc -> {
            check("cleared table has no pools", json(file(ZOMBIE)).getAsJsonArray("pools").isEmpty(), text(file(ZOMBIE)));
            var drops = killZombie();
            check("a cleared zombie drops nothing", drops.isEmpty(), drops.toString());
            shot("loot-cleared");
            click("undo");
        });
        when(() -> !panel().devOurs() && !panel().devBusy(), mc -> check("undo after clear", !Files.exists(file(ZOMBIE)), "still there"));

        // ---- a file someone else wrote ----
        step(mc -> {
            try {
                Files.createDirectories(file(IGLOO).getParent());
                Files.writeString(file(IGLOO), FOREIGN, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }

            type("search", "igloo chest");
        });
        idle(mc -> pickRow(IGLOO));

        // ---- a tag entry and a nested table, the latter picked from the server's suggestions ----
        idle(mc -> {
            addedPool = pools().size();
            click("addPool");
        });
        step(mc -> click("e" + addedPool + ".0.type"));
        step(mc -> {
            type("e" + addedPool + ".0.name", "c:gems/emerald");
            click("p" + addedPool + ".add");
        });
        step(mc -> click("e" + addedPool + ".1.type"));
        step(mc -> click("e" + addedPool + ".1.type"));
        step(mc -> type("e" + addedPool + ".1.name", "simple dun"));
        step(mc -> {
        });
        step(mc -> {
            shot("loot-table-suggest");
            int[] at = panel().devHintPoint(DUNGEON);
            check("loot table suggestions come from the server", at != null, "no such line");
            if (at != null)
                clickAt(at[0], at[1]);
        });
        step(mc -> {
            var entries = pools().get(addedPool).getAsJsonObject().getAsJsonArray("entries");
            var tag = entries.get(0).getAsJsonObject();
            var nested = entries.get(1).getAsJsonObject();
            check("tag entry", "minecraft:tag".equals(tag.get("type").getAsString()) && "c:gems/emerald".equals(tag.get("name").getAsString())
                    && tag.get("expand").getAsBoolean(), tag.toString());
            check("nested table entry", "minecraft:loot_table".equals(nested.get("type").getAsString()) && DUNGEON.equals(nested.get("value").getAsString()),
                    nested.toString());
            click("save");
        });
        when(() -> screen().devStatus().contains("Replace"), mc -> {
            check("a foreign file is not overwritten", FOREIGN.equals(text(file(IGLOO))), text(file(IGLOO)));
            shot("loot-replace");
        });
        step(mc -> click("save"));
        when(() -> panel().devOurs() && !panel().devBusy(), mc -> {
            check("Replace writes ours and keeps a copy", json(file(IGLOO)).has("foxstweaks_workbench")
                    && FOREIGN.equals(text(file(IGLOO).resolveSibling("igloo_chest.json.bak"))), text(file(IGLOO)));
            check("the loaded table has the tag and the nested table", live(IGLOO).contains("c:gems/emerald") && live(IGLOO).contains(DUNGEON), live(IGLOO));
            click("undo");
        });
        when(() -> !panel().devOurs() && !panel().devBusy(), mc -> check("undo puts the foreign file back", FOREIGN.equals(text(file(IGLOO))), text(file(IGLOO))));

        // ---- another pack's file wins: say so ----
        step(mc -> type("search", "desert pyramid"));
        idle(mc -> pickRow(SHADOWED));
        idle(mc -> click("save"));
        when(() -> panel().devOurs() && !panel().devBusy(), mc -> {
            check("a table another pack overrides is reported", screen().devStatus().contains("wins over it"), screen().devStatus());
            shot("loot-shadowed");
            click("undo");
        });
        when(() -> !panel().devOurs() && !panel().devBusy(), mc -> check("shadowed edit undone", !Files.exists(file(SHADOWED)), "still there"));

        // ---- block item: its table, alternatives, silk touch ----
        step(mc -> {
            server(p -> {
                var pick = new ItemStack(Items.DIAMOND_PICKAXE);
                pick.enchant(p.serverLevel().holderLookup(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH), 1);
                p.setItemInHand(InteractionHand.MAIN_HAND, pick);
                return true;
            });
            open(new ItemStack(Items.DIAMOND_ORE));
        });
        idle(mc -> {
            check("a block item opens its table", ORE.equals(panel().devSelected()) && panel().devTable() != null, panel().devSelected());
            check("its alternatives are editable rows", panel().devReveal("e0.0.0.name") && panel().devReveal("e0.0.1.name"), "no child rows");
            panel().devScrollForm(0);
            shot("loot-ore");
        });
        step(mc -> click("view.preview"));
        idle(mc -> {
            check("bare hand: diamonds", previewRow("minecraft:diamond") != null && previewRow("minecraft:diamond_ore") == null, String.valueOf(panel().devPreview()));
            click("tool");
        });
        // The server drops a second roll within 300 ms; the panel asks again by itself.
        idle(mc -> {
            check("held silk touch: the ore", previewRow("minecraft:diamond_ore") != null && previewRow("minecraft:diamond") == null, String.valueOf(panel().devPreview()));
            shot("loot-silk");
        });
        step(mc -> {
            click("view.form");
            type("search", "simple dungeon");
        });
        idle(mc -> pickRow(DUNGEON));
        idle(mc -> click("undo"));
        when(() -> !panel().devOurs() && !panel().devBusy(), mc -> check("chest undone", !live(DUNGEON).contains("minecraft:diamond\""), live(DUNGEON)));

        step(mc -> finish(mc));
        NeoForge.EVENT_BUS.addListener(LootCheck::onTick);
    }

    private static void cleanFiles(Minecraft mc) {
        Path game = mc.gameDirectory.toPath();

        for (String rel : List.of("kubejs/data/minecraft/loot_table", "config/openloader/packs/foxstweaks-workbench", "config/paxi/datapacks/foxstweaks-workbench"))
            delete(game.resolve(rel));
    }

    private static void delete(Path p) {
        if (!Files.exists(p))
            return;

        try (var walk = Files.walk(p)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
        } catch (IOException ignored) {
        }
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void finish(Minecraft mc) {
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        cleanFiles(mc);

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-loot-check.txt"), REPORT);
        } catch (IOException ex) {
            LOG.error("Loot check report", ex);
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
        boolean ready;

        try {
            ready = step.ready().getAsBoolean();
        } catch (RuntimeException ex) {
            ready = false;
        }

        if (!ready && ++waited < 900)
            return;

        boolean timedOut = !ready;

        if (timedOut)
            check("step " + (index + 1) + " got its answer within 45 s", false, "screen " + mc.screen
                    + (mc.screen instanceof DataWorkbenchScreen w ? ", status '" + w.devStatus() + "'" : ""));

        waited = 0;
        wait = 12;
        index++;

        try {
            // A timed-out step is skipped, but the last one still has to write the report.
            if (!timedOut)
                step.run().accept(mc);
        } catch (Throwable t) {
            check("step " + index + " no exception", false, t.toString());
            LOG.error("Loot check crashed", t);
            shot("loot-crash");
            index = STEPS.size();
            finish(mc);
        }
    }

    private static void check(String name, boolean ok, String why) {
        if (!ok)
            failures++;

        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : ": " + (why.length() > 600 ? why.substring(0, 600) : why)));
    }

    private static void log(String s) {
        REPORT.add(s);
        LOG.info("Loot check: {}", s);
    }

    private static void createWorld(Minecraft mc) {
        delete(mc.gameDirectory.toPath().resolve("saves").resolve(WORLD));
        var settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private LootCheck() {
    }
}
