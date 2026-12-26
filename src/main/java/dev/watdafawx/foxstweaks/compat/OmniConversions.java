package dev.watdafawx.foxstweaks.compat;

import appeng.api.parts.IPartHost;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Items that turn a placed machine into a better one when used on it, from addons Omni Upgrades does not know. Each
 * converts exactly one thing, listed here: the item itself is only ever used on a target that matches, because Omni fills
 * a machine until the install fails.
 */
public final class OmniConversions {
    private static final String APPLIED_CREATE = "com.loliball.appliedcreate.patternprovider.AndesitePatternProvider";

    private OmniConversions() {
    }

    private enum Conversion {
        EXPANDED_PROVIDER("expandedae:exp_pattern_provider_upgrade") {
            @Override
            boolean matchesBlock(Level level, BlockPos pos) {
                return isClass(level.getBlockEntity(pos), "appeng.blockentity.crafting.PatternProviderBlockEntity");
            }

            @Override
            boolean matchesPart(Object part) {
                return isClass(part, "appeng.parts.crafting.PatternProviderPart");
            }
        },
        BRASS_PROVIDER("appliedcreate:brass_pattern_provider_upgrade") {
            @Override
            boolean matchesBlock(Level level, BlockPos pos) {
                return isClass(level.getBlockEntity(pos), APPLIED_CREATE + "BlockEntity");
            }

            @Override
            boolean matchesPart(Object part) {
                return isClass(part, APPLIED_CREATE + "Part");
            }
        },
        DENSE_ROUTER("merouter:dense_me_router_upgrade") {
            @Override
            boolean matchesBlock(Level level, BlockPos pos) {
                return isBlock(level, pos, "merouter:me_router");
            }
        },
        MYSTIC_ROUTER("merouter:mystic_me_router_upgrade") {
            @Override
            boolean matchesBlock(Level level, BlockPos pos) {
                return isBlock(level, pos, "merouter:dense_me_router");
            }
        };

        private final String item;

        Conversion(String item) {
            this.item = item;
        }

        abstract boolean matchesBlock(Level level, BlockPos pos);

        boolean matchesPart(Object part) {
            return false;
        }
    }

    private static boolean isClass(@Nullable Object object, String name) {
        return object != null && object.getClass().getName().equals(name);
    }

    private static boolean isBlock(Level level, BlockPos pos, String id) {
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString().equals(id);
    }

    @Nullable
    private static Conversion of(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        for (var conversion : Conversion.values()) {
            if (conversion.item.equals(id)) {
                return conversion;
            }
        }
        return null;
    }

    public static boolean isConversion(ItemStack stack) {
        return of(stack) != null;
    }

    /** Machines the connected search may walk through, converted ones included, so a mixed row stays connected. */
    public static boolean isMachine(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PatternProviderLogicHost
                || BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).getNamespace().equals("merouter");
    }

    public static boolean canAccept(Level level, BlockPos pos, ItemStack stack) {
        return target(level, pos, of(stack)) != null;
    }

    public static boolean install(Player player, InteractionHand hand, Level level, BlockPos pos, ItemStack stack) {
        // Some of these report success on the client without changing anything; the server does the work.
        if (level.isClientSide) {
            return false;
        }
        var target = target(level, pos, of(stack));
        return target != null
                && stack.getItem().useOn(new UseOnContext(player, hand, target)).consumesAction();
    }

    /** Where to use the item: the block itself, or a point on the first cable part it converts. */
    @Nullable
    private static BlockHitResult target(Level level, BlockPos pos, @Nullable Conversion conversion) {
        if (conversion == null) {
            return null;
        }
        if (conversion.matchesBlock(level, pos)) {
            return new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        }
        if (level.getBlockEntity(pos) instanceof IPartHost host) {
            for (var side : Direction.values()) {
                if (conversion.matchesPart(host.getPart(side))) {
                    var normal = Vec3.atLowerCornerOf(side.getNormal());
                    return new BlockHitResult(Vec3.atCenterOf(pos).add(normal.scale(0.4375)), side, pos, false);
                }
            }
        }
        return null;
    }
}
