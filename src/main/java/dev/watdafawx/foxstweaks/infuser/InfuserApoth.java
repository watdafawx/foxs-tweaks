package dev.watdafawx.foxstweaks.infuser;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Registers the {@link InfuserStats} attachment. Registered unconditionally: an attachment type is plain data, it names
 * no Enchanting Infuser or Apothic class, and registering it on a pack without them costs nothing. It lives on the
 * infuser's block entity, so NeoForge saves it with the block and drops it with the block.
 */
public final class InfuserApoth {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, FoxsTweaks.MODID);

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<InfuserStats>> STATS =
            ATTACHMENTS.register("infuser_stats", () -> AttachmentType.builder(() -> InfuserStats.DEFAULT)
                    .serialize(InfuserStats.CODEC)
                    .build());

    private InfuserApoth() {
    }
}
