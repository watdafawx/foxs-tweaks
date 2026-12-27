package dev.watdafawx.foxstweaks.wires.engine;

import appeng.api.stacks.AEKey;
import dev.watdafawx.foxstweaks.wires.Kind;
import gripe._90.arseng.me.key.SourceKey;

/** Ars Énergistique. */
final class MeSource implements MeKeys {
    @Override
    public AEKey key(Object what) {
        return SourceKey.KEY;
    }

    @Override
    public Object what(AEKey key) {
        return key == SourceKey.KEY ? Kind.SOURCE : null;
    }
}
