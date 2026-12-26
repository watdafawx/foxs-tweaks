package dev.watdafawx.foxstweaks.client.dev;

import dev.shadowsoffire.apothic_enchanting.table.EnchantmentTableStats;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** The Apothic half of {@link RavenShelfCheck}: what a table really reads. */
final class RavenShelfCheckApoth {
    record Read(float eterna, float quanta, float arcana, int clues, boolean treasure, boolean stable) {
    }

    static Read gather(Level level, BlockPos table) {
        var s = EnchantmentTableStats.gatherStats(level, table);
        return new Read(s.eterna(), s.quanta(), s.arcana(), s.clues(), s.treasure(), s.stable());
    }

    /** What the Enchanting Infuser's open menu makes of the shelves around it; null when that menu is not open. */
    static Read infuser(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        var state = menu instanceof dev.watdafawx.foxstweaks.infuser.InfuserMenuAccess m ? dev.watdafawx.foxstweaks.compat.InfuserApothServer.state(m) : null;
        if (state == null)
            return null;

        var s = state.shelves();
        return new Read(state.shelfEterna(), s.quanta(), s.arcana(), s.clues(), s.treasure(), s.stable());
    }

    private RavenShelfCheckApoth() {
    }
}
