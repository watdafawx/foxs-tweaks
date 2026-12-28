package dev.watdafawx.foxstweaks.client.quantum;

import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.quantum.CrafterStatus;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;

/**
 * The pattern slots as one dark rail of nine bays: a light face under the item, a frame of one pixel and five lamps below, all in the state's
 * colour. A port of the approved mock (art/quantum-crafter/rack), numbers included; {@code t} is in ticks.
 */
final class QuantumRack {
    private static final int RACK = 0xFF2A2838, EDGE = 0xFF413F54;
    private static final int HEIGHT = 23, PITCH = 18, FRAME = 18, AROUND = 4 * (FRAME - 1);
    /** AdvancedAE's screen, for the plain slot and the light line below slots, in the colours of the player's resource pack. */
    private static final ResourceLocation SCREEN = ResourceLocation.parse("ae2:textures/guis/quantum_crafter.png");
    /** How much of the slot's face covers the item of a pattern that is off. */
    private static final int FADED = 0x8C000000;
    /** The shadow along the upper edge of a slot that is off. */
    private static final int OFF_TOP = 0xFF7C7E95;

    /** One slot: where its item is on the screen, and what it does. */
    record Bay(Slot slot, int x, int y, CrafterStatus status, RackLook look) {
    }

    private record Rail(int x, int y, int width) {
    }

    private QuantumRack() {
    }

    /** Below buttons and items. */
    static void below(GuiGraphics graphics, List<Bay> bays, long t) {
        var rails = rails(bays);

        // Together, or each of some hundred little rectangles would be a draw call of its own.
        graphics.drawManaged(() -> {
            for (var rail : rails)
                rail(graphics, rail.x, rail.y, rail.width);

            for (var bay : bays)
                face(graphics, bay, t);
        });

        for (var bay : bays)
            picture(graphics, bay, t);

        // The line of light below a slot, from below AdvancedAE's first one.
        var first = bays.getFirst().slot;

        for (var rail : rails)
            graphics.blit(SCREEN, rail.x, rail.y + HEIGHT, rail.width, 1, first.x, first.y + 16, 16, 1, 256, 256);

        graphics.drawManaged(() -> bays.forEach(bay -> lights(graphics, bay, t)));
    }

    /** Above the items: those that are off fade into their slot. */
    static void above(GuiGraphics graphics, List<Bay> bays) {
        for (var bay : bays)
            if (bay.look == RackLook.OFF) {
                int x = bay.slot.x, y = bay.slot.y;
                graphics.fill(x, y, x + 16, y + 1, FADED | OFF_TOP & 0xFFFFFF);
                graphics.fill(x, y + 1, x + 16, y + 16, FADED | bay.look.face & 0xFFFFFF);
            }
    }

    /** One for every run of slots side by side: a single one, unless another mod moved them. */
    private static List<Rail> rails(List<Bay> bays) {
        var all = new ArrayList<Rail>();

        for (var i = 0; i < bays.size(); i++) {
            var bay = bays.get(i);

            if (i > 0 && bay.y == bays.get(i - 1).y && bay.x == bays.get(i - 1).x + PITCH)
                all.set(all.size() - 1, new Rail(all.getLast().x, all.getLast().y, all.getLast().width + PITCH));
            else
                all.add(new Rail(bay.x - 3, bay.y - 2, PITCH + 4));
        }

        return all;
    }

    /** Its corners stay open, which rounds it off on a panel of any colour. */
    private static void rail(GuiGraphics graphics, int x, int y, int width) {
        graphics.fill(x + 1, y, x + width - 1, y + 1, EDGE);
        graphics.fill(x, y + 1, x + width, y + HEIGHT - 1, EDGE);
        graphics.fill(x + 1, y + HEIGHT - 1, x + width - 1, y + HEIGHT, EDGE);
        graphics.fill(x + 1, y + 1, x + width - 1, y + HEIGHT - 1, RACK);
    }

    private static void face(GuiGraphics graphics, Bay bay, long t) {
        int x = bay.x, y = bay.y;
        var look = bay.look;
        graphics.renderOutline(x - 1, y - 1, FRAME, FRAME, look == RackLook.OFF ? 0xFF5A586E : look == RackLook.EMPTY ? 0xFF6A6980 : look.lo);
        graphics.fill(x, y, x + 16, y + 16, look.face);

        if (look == RackLook.OFF)
            graphics.fill(x, y, x + 16, y + 1, OFF_TOP);

        if (look == RackLook.WAIT) {
            var up = (int) (t * 2 / 3 % 22);

            if (up < 16) {
                graphics.fill(x, y + 15 - up, x + 16, y + 16 - up, 0xFFC6E8F4);

                if (up > 0)
                    graphics.fill(x, y + 16 - up, x + 16, y + 17 - up, 0xFFB2CFE0);
            }
        }
    }

    private static void picture(GuiGraphics graphics, Bay bay, long t) {
        switch (bay.look) {
            case CRAFT -> RackTextures.GRID.draw(graphics, bay.x, bay.y, t);
            case BAD -> RackTextures.CIRCUIT.draw(graphics, bay.x, bay.y, t);
            case CPU -> RackTextures.ASSEMBLER.draw(graphics, bay.x, bay.y, t);
            case EMPTY -> {
                graphics.blit(SCREEN, bay.x, bay.y, bay.slot.x, bay.slot.y, 16, 16);

                // As AdvancedAE marks a pattern it cannot use. Its own mark lies under the rail.
                if (bay.status.state() == CrafterStatus.State.INVALID)
                    graphics.fill(bay.x, bay.y, bay.x + 16, bay.y + 16, 0x7FFF0000);
            }
            default -> {
            }
        }
    }

    private static void lights(GuiGraphics graphics, Bay bay, long t) {
        int x = bay.x - 1, y = bay.y - 1;
        var look = bay.look;

        switch (look) {
            case CRAFT -> {
                for (var start : new int[] {0, AROUND / 2})
                    for (var tail = 9; tail >= 0; tail--)
                        dot(graphics, x, y, (int) ((t * 3 / 2 + start - tail) % AROUND), tail < 2 ? look.hi : look.mid);
            }
            case WAIT -> {
                corners(graphics, x, y, 3, look.mid);

                // Up both sides from the middle of the lower edge.
                for (var start : new int[] {0, AROUND / 4})
                    for (var tail = 4; tail >= 0; tail--) {
                        var at = (int) ((t + start) % (AROUND / 2)) - tail;

                        if (at < 0 || at > 25)
                            continue;

                        dot(graphics, x, y, 42 - at, tail == 0 ? look.hi : look.mid);
                        dot(graphics, x, y, 43 + at, tail == 0 ? look.hi : look.mid);
                    }
            }
            case BAD -> {
                corners(graphics, x, y, 6, look.blink(t));
                graphics.fill(x + 7, y, x + 11, y + 1, RACK);
                graphics.fill(x + 7, y + 17, x + 11, y + 18, RACK);
                graphics.fill(x, y + 7, x + 1, y + 11, RACK);
                graphics.fill(x + 17, y + 7, x + 18, y + 11, RACK);
            }
            case CPU -> corners(graphics, x, y, 5, switch ((int) (t / 5 % 6)) {
                case 0 -> look.lo;
                case 1, 5 -> 0xFFA87530;
                case 2, 4 -> 0xFFD49A3A;
                default -> look.mid;
            });
            case LIMIT -> corners(graphics, x, y, 2, look.mid);
            default -> {
            }
        }

        for (var i = 0; i < RackLook.LAMPS; i++) {
            var colour = look.lamp(i, t, bay.status);

            if (colour != 0)
                graphics.fill(x + 2 + i * 3, y + 19, x + 4 + i * 3, y + 21, colour);
        }
    }

    /** Pixel i of the frame, clockwise from the upper left. */
    private static void dot(GuiGraphics graphics, int x, int y, int i, int colour) {
        var at = Math.floorMod(i, AROUND);
        var side = FRAME - 1;
        int dx = at < side ? at : at < 2 * side ? side : at < 3 * side ? 3 * side - at : 0;
        int dy = at < side ? 0 : at < 2 * side ? at - side : at < 3 * side ? side : AROUND - at;
        graphics.fill(x + dx, y + dy, x + dx + 1, y + dy + 1, colour);
    }

    private static void corners(GuiGraphics graphics, int x, int y, int length, int colour) {
        for (var right : new int[] {0, 1})
            for (var low : new int[] {0, 1}) {
                int left = x + right * (FRAME - length), top = y + low * (FRAME - length), side = x + right * (FRAME - 1), edge = y + low * (FRAME - 1);
                graphics.fill(left, edge, left + length, edge + 1, colour);
                graphics.fill(side, top, side + 1, top + length, colour);
            }
    }
}
