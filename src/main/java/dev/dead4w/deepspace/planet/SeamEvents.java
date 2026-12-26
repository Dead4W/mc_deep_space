package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

import java.util.HashMap;
import java.util.List;

/** Blasts and blows that reach over a seam. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class SeamEvents {
    private SeamEvents() {}

    private static boolean echoing;

    /** The same blast on the other side, before this one breaks its blocks: those in both levels drop once. */
    @SubscribeEvent
    static void blast(ExplosionEvent.Detonate event) {
        if (echoing || !(event.getLevel() instanceof ServerLevel level)) return;
        var blast = event.getExplosion();
        var at = blast.center();
        var hit = new HashMap<Player, Vec3>();
        var broken = new HashMap<ServerLevel, List<net.minecraft.core.BlockPos>>();
        echoing = true;
        try {
            SeamQuery.frames(level, new AABB(at, at).inflate(blast.radius() * 2 + 1), frame -> {
                var there = frame.out(at);
                // Over a pole the blast itself reaches what lies in the next strip
                if (!frame.holds(at.x) || !frame.level().hasChunkAt(net.minecraft.core.BlockPos.containing(there))) return;
                var twin = new Explosion(frame.level(), blast.getDirectSourceEntity(), blast.damageSource, blast.damageCalculator,
                        there.x, there.y, there.z, blast.radius(), blast.fire, blast.getBlockInteraction(),
                        blast.getSmallExplosionParticles(), blast.getLargeExplosionParticles(), blast.getExplosionSound());
                twin.explode();
                hit.putAll(twin.getHitPlayers());
                // On one map the blocks across the edge are this blast's own (SeamBlocksMixin)
                if (frame.level() == level || !twin.interactsWithBlocks()) return;
                broken.put(frame.level(), List.copyOf(twin.getToBlow()));
                twin.finalizeExplosion(false);
            });
        } finally {
            echoing = false;
        }
        SeamQuery.echo(level, null, at, 64, frame -> {
            var there = frame.out(at);
            return new ClientboundExplodePacket(there.x, there.y, there.z, blast.radius(),
                    broken.getOrDefault(frame.level(), List.of()), null, blast.getBlockInteraction(),
                    blast.getSmallExplosionParticles(), blast.getLargeExplosionParticles(), blast.getExplosionSound());
        });
        hit.forEach((player, push) -> {
            if (player instanceof net.minecraft.server.level.ServerPlayer p)
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(p.getId(), p.getDeltaMovement()));
        });
    }

    /** Away from where the attacker is seen, not from the far side of the map. */
    @SubscribeEvent
    static void knock(LivingKnockBackEvent event) {
        LivingEntity hit = event.getEntity();
        if (Math.abs(event.getRatioX()) < SeamQuery.NEAR) return;
        Planet planet = Planet.of(hit.level().dimension());
        if (planet == null) return;
        var from = SeamView.image(planet, hit.getX() + event.getRatioX(), hit.getZ() + event.getRatioZ(), hit.getX(), hit.getZ());
        if (from == null) return;
        event.setRatioX(from.x() - hit.getX());
        event.setRatioZ(from.z() - hit.getZ());
    }

    /** A rider and its mount must share a level. */
    @SubscribeEvent
    static void mount(EntityMountEvent event) {
        if (event.isMounting() && event.getEntityBeingMounted() != null
                && event.getEntityMounting().level() != event.getEntityBeingMounted().level()) event.setCanceled(true);
    }
}
