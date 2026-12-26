package dev.watdafawx.foxstweaks.client.raven;

import dev.watdafawx.foxstweaks.raven.RavenShelf;
import dev.watdafawx.foxstweaks.raven.RavenShelfBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Client side of the Bookshelf of the Raven. Wired from {@link RavenShelf#init}, so it only exists when the block does. */
public final class RavenShelfClient implements RavenShelf.ClientHooks {
    private RavenShelfClient() {
    }

    public static void init(IEventBus modBus) {
        RavenShelf.client = new RavenShelfClient();
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerBlockEntityRenderer(RavenShelf.BLOCK_ENTITY.get(), RavenShelfRenderer::new));
    }

    @Override
    public void openScreen(BlockPos pos) {
        var mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getBlockEntity(pos) instanceof RavenShelfBlockEntity shelf)
            mc.setScreen(new RavenShelfScreen(shelf));
    }

    @Override
    public void tick(RavenShelfBlockEntity shelf) {
        RavenShelfFx.of(shelf).tick();
    }

    /** Vanilla's flying rune, in one of the slider colours by their share, more of them the higher the sliders. */
    @Override
    public void tableParticle(Level level, RandomSource random, BlockPos table, BlockPos offset) {
        var mc = Minecraft.getInstance();
        if (!(level.getBlockEntity(table.offset(offset)) instanceof RavenShelfBlockEntity shelf) || mc.particleEngine == null)
            return;

        var s = shelf.settings().capped();
        int total = s.eterna() + s.quanta() + s.arcana();
        if (total == 0 || random.nextInt(300) > 30 + total / 2)
            return;

        int at = random.nextInt(total);
        int color = RavenShelfFx.STAT_COLORS[at < s.eterna() ? 0 : at < s.eterna() + s.quanta() ? 1 : 2];
        var particle = mc.particleEngine.createParticle(ParticleTypes.ENCHANT, table.getX() + 0.5, table.getY() + 2.0, table.getZ() + 0.5,
                offset.getX() + random.nextFloat() - 0.5, offset.getY() - random.nextFloat() - 1.0F, offset.getZ() + random.nextFloat() - 0.5);
        if (particle != null)
            particle.setColor((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F);
    }
}
