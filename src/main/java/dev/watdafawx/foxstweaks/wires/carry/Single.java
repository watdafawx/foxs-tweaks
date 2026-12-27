package dev.watdafawx.foxstweaks.wires.carry;

import java.util.Optional;

import dev.watdafawx.foxstweaks.wires.Kind;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A kind that is only one thing, so there is nothing to choose or to tell apart. It stands for itself. */
abstract class Single implements Carrier {
    private final Kind kind;

    Single(Kind kind) {
        this.kind = kind;
    }

    @Override
    public Object type(Object what) {
        return kind;
    }

    @Override
    public Object of(Object type) {
        return kind;
    }

    @Override
    public Object copy(Object what) {
        return kind;
    }

    @Override
    public boolean same(Object a, Object b) {
        return true;
    }

    @Override
    public Tag save(Object what, HolderLookup.Provider registries) {
        return ByteTag.ONE;
    }

    @Override
    public Optional<?> load(Tag tag, HolderLookup.Provider registries) {
        return Optional.of(kind);
    }

    @Override
    public Registry<?> registry() {
        return null;
    }

    @Override
    public Component name(Object type) {
        return Component.translatable("foxstweaks.wires.gui.kind." + kind.name().toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    public Object named(ItemStack stack) {
        return null;
    }
}
