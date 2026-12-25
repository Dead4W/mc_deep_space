package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.PlayerTiltPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Player models in free flight ({@link FreeLook}) take the whole orientation of the view: the body turns, pitches and
 * rolls with it about the middle of the hitbox, the head looks straight ahead. Entering and leaving free flight blends
 * with the usual upright body. Other players' orientations come from the server ({@link PlayerTiltPayload}).
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class FreeLookModel {
    /** Part of the blend per tick: a quarter of a second in all. */
    private static final float BLEND = 0.2f;

    private static final class Tilt {
        final Quaternionf target = new Quaternionf(), view = new Quaternionf(), viewO = new Quaternionf();
        boolean on;
        float weight, weightO;

        void tick() {
            weightO = weight;
            weight = Mth.clamp(weight + (on ? BLEND : -BLEND), 0, 1);
            viewO.set(view);
            view.slerp(target, 0.5f).normalize();
        }

        float weight(float partial) {
            float w = Mth.lerp(partial, weightO, weight);
            return w * w * (3 - 2 * w);
        }
    }

    private static final Tilt OWN = new Tilt();
    private static final Map<UUID, Tilt> OTHERS = new HashMap<>();
    private static final Quaternionf SENT = new Quaternionf();
    private static boolean sentOn;
    /** While the level is drawn: the inventory's figure of the player stays upright. */
    private static boolean inLevel;
    /** The player whose model is being posed, and how far it is turned to the free orientation. */
    private static LivingEntity posed;
    private static float posedWeight;

    private FreeLookModel() {}

    public static void receive(PlayerTiltPayload p) {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(p.player()) instanceof AbstractClientPlayer player)
                || player instanceof LocalPlayer) return;
        Tilt t = OTHERS.get(player.getUUID());
        if (t == null) {
            if (!p.on()) return;
            OTHERS.put(player.getUUID(), t = new Tilt());
        }
        if (p.on() && t.weight == 0) {
            t.view.set(p.view());
            t.viewO.set(p.view());
        }
        t.target.set(p.view());
        t.on = p.on();
    }

    /** Turns the pose so that the renderer's own body yaw ends up as the free orientation ({@code FreeLookModelMixin}). */
    public static void pose(AbstractClientPlayer p, PoseStack poses, float bodyYaw, float partial, float scale) {
        posed = null;
        if (!inLevel || p.isPassenger() || p.deathTime > 0 || p.hasPose(Pose.SLEEPING) || p.isFallFlying()) return;
        boolean own = p == Minecraft.getInstance().player;
        Tilt t = own ? OWN : OTHERS.get(p.getUUID());
        if (t == null) return;
        float w = t.weight(partial);
        if (w <= 0) return;
        Quaternionf view = own ? FreeLook.orientation(p, partial) : new Quaternionf(t.viewO).slerp(t.view, partial);
        Quaternionf body = Axis.YP.rotationDegrees(180 - bodyYaw);
        Quaternionf turn = new Quaternionf(body).slerp(view, w).mul(body.conjugate(new Quaternionf())).normalize();
        float middle = p.getBbHeight() / 2 / scale;
        poses.translate(0, middle, 0);
        poses.mulPose(turn);
        poses.translate(0, -middle, 0);
        posed = p;
        posedWeight = w;
    }

    /** The head's turn against the body: none once the body itself has the view's orientation. */
    public static float head(LivingEntity e, float angle) {
        return e == posed ? angle * (1 - posedWeight) : angle;
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post e) {
        LocalPlayer p = Minecraft.getInstance().player;
        OWN.on = p != null && FreeLook.on();
        OWN.tick();
        OTHERS.values().removeIf(t -> !t.on && t.weight == 0 && t.weightO == 0);
        OTHERS.values().forEach(Tilt::tick);
        if (p == null || p.connection == null) return;
        Quaternionf view = FreeLook.orientation(p, 1);
        // q and −q are the same orientation
        if (OWN.on == sentOn && (!sentOn || Math.abs(view.dot(SENT)) > 0.999999f)) return;
        sentOn = OWN.on;
        SENT.set(view);
        PacketDistributor.sendToServer(new PlayerTiltPayload(p.getId(), sentOn, view));
    }

    @SubscribeEvent
    static void leave(EntityLeaveLevelEvent e) {
        if (e.getLevel().isClientSide && e.getEntity() instanceof AbstractClientPlayer p) OTHERS.remove(p.getUUID());
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut e) {
        OTHERS.clear();
        sentOn = false;
        OWN.weight = OWN.weightO = 0;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void levelStart(ViewportEvent.ComputeCameraAngles e) {
        inLevel = true;
    }

    @SubscribeEvent
    static void levelEnd(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        inLevel = false;
        posed = null;
    }
}
