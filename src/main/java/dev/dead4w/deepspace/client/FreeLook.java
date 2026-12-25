package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.dead4w.deepspace.planet.Space;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * Six-degrees-of-freedom view, as in SE, while flying: on the jetpack, in creative/spectator flight, or adrift in
 * space. The mouse turns the view about its own axes (no limit looking up or down: you can loop over), Q/E roll it.
 * The camera keeps the whole orientation; the player's yaw/pitch follow its forward direction (what the server, the
 * crosshair and the body see). Flight controls go along the view's own axes ({@link #forward()} …). On landing the
 * roll levels out smoothly.
 * <p>
 * Orientation = the camera's rotation, the same as {@code Camera.setRotation}: rotationYXZ(π − yaw, −pitch, −roll).
 */
public final class FreeLook {
    private static final String CAT = "key.categories.deep_space.flight";
    public static final KeyMapping ROLL_LEFT = new KeyMapping("key.deep_space.flight.roll_left", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Q, CAT);
    public static final KeyMapping ROLL_RIGHT = new KeyMapping("key.deep_space.flight.roll_right", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_E, CAT);
    /** Free orientation on/off: off = the usual view (horizon level, pitch within ±90). */
    public static final KeyMapping TOGGLE = new KeyMapping("key.deep_space.flight.free_look", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, CAT);
    /** Degrees per second. */
    static final float ROLL_SPEED = 90, LEVEL_RATE = 6;

    private static final Quaternionf Q = new Quaternionf();
    private static boolean on, levelling, free = false; // usual orientation by default; V turns free look on
    private static long last;
    private static Quaternionf cockpitView;
    private static LocalPlayer cockpitPilot;

    private FreeLook() {}

    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> {
            e.register(ROLL_LEFT);
            e.register(ROLL_RIGHT);
            e.register(TOGGLE);
        });
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerBelow(
                net.neoforged.neoforge.client.gui.VanillaGuiLayers.CHAT, dev.dead4w.deepspace.DeepSpace.id("flight_hint"), FreeLook::hint));
        NeoForge.EVENT_BUS.addListener(FreeLook::camera);
        // the roll keys share Q (drop) and maybe E (inventory): while flying they only roll
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Pre e) -> {
            LocalPlayer pl = Minecraft.getInstance().player;
            while (TOGGLE.consumeClick()) if (pl != null && !Space.is(pl.level()) && flying(pl)) {
                free = !free;
                pl.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        free ? "hud.deep_space.flight.free_on" : "hud.deep_space.flight.free_off"), true);
            }
            if (!on) return;
            var o = Minecraft.getInstance().options;
            for (KeyMapping k : new KeyMapping[]{o.keyDrop, o.keyInventory, o.keySwapOffhand})
                if (k.getKey().equals(ROLL_LEFT.getKey()) || k.getKey().equals(ROLL_RIGHT.getKey())) while (k.consumeClick()) ;
        });
    }

    /** Free look should drive this player now. */
    public static boolean wanted(LocalPlayer p) {
        return (Space.is(p.level()) || free) && flying(p);
    }

    /** In flight: jetpack, creative/spectator flying, adrift in space. */
    public static boolean flying(LocalPlayer p) {
        if (p.isPassenger() || p.isFallFlying()) return false;
        if (p.getAbilities().flying || FlightControls.jetpackActive(p)) return true;
        return Space.is(p.level())
                && p.getAttributeValue(Attributes.GRAVITY) < 1e-4;
    }

    public static boolean on() {
        return on;
    }

    /** The view's whole orientation, or the upright one of the player's yaw and pitch when not free. */
    static Quaternionf orientation(net.minecraft.world.entity.player.Player p, float partial) {
        return on || levelling ? new Quaternionf(Q) : of(p.getViewYRot(partial), p.getViewXRot(partial), 0);
    }

    public static Vec3 forward() {
        return axis(0, 0, -1);
    }

    public static Vec3 up() {
        return axis(0, 1, 0);
    }

    public static Vec3 left() {
        return axis(-1, 0, 0);
    }

    private static Vec3 axis(float x, float y, float z) {
        Vector3f v = Q.transform(new Vector3f(x, y, z));
        return new Vec3(v.x, v.y, v.z);
    }

    static Quaternionf of(float yaw, float pitch, float roll) {
        return new Quaternionf().rotationYXZ((float) Math.PI - yaw * Mth.DEG_TO_RAD, -pitch * Mth.DEG_TO_RAD, -roll * Mth.DEG_TO_RAD);
    }

    /** yaw, pitch, roll (degrees) of an orientation; pitch within ±90. */
    static float[] angles(Quaternionf q) {
        Vector3f e = q.getEulerAnglesYXZ(new Vector3f());
        return new float[]{180 - e.y * Mth.RAD_TO_DEG, -e.x * Mth.RAD_TO_DEG, -e.z * Mth.RAD_TO_DEG};
    }

    /** Mouse look while free: about the view's own axes. True when handled ({@code FreeLookTurnMixin}). */
    public static boolean turn(LocalPlayer p, double dYaw, double dPitch) {
        if (!on || p.isPassenger()) return false;
        Q.rotateY(-(float) dYaw * Mth.DEG_TO_RAD).rotateX(-(float) dPitch * Mth.DEG_TO_RAD).normalize();
        apply(p);
        return true;
    }

    /** The player's yaw/pitch follow the view, continuing the yaw (no jumps by 360°). */
    private static void apply(LocalPlayer p) {
        float[] a = angles(Q);
        float yaw = p.getYRot() + Mth.wrapDegrees(a[0] - p.getYRot());
        p.setYRot(yaw);
        p.setXRot(a[1]);
        p.yRotO = yaw;
        p.xRotO = a[1];
    }

    private static void update(LocalPlayer p) {
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        boolean want = wanted(p);
        if (cockpitView != null && !p.isPassenger()) {
            if (want && p == cockpitPilot && Space.is(p.level())) {
                Q.set(cockpitView);
                on = true;
                levelling = false;
                apply(p);
            }
            cockpitView = null;
            cockpitPilot = null;
        }
        if (want && !on) {
            if (!levelling) Q.set(of(p.getYRot(), p.getXRot(), 0));
            on = true;
            levelling = false;
        } else if (!want && on) {
            on = false;
            levelling = true;
        }
        if (on || levelling) {
            // something else turned the player (teleport, server): follow it, keep the roll
            float[] a = angles(Q);
            if (Math.abs(Mth.wrapDegrees(p.getYRot() - a[0])) > 0.5f || Math.abs(p.getXRot() - a[1]) > 0.5f)
                Q.set(of(p.getYRot(), p.getXRot(), a[2]));
        }
        if (on && Minecraft.getInstance().screen == null) {
            int r = (ROLL_RIGHT.isDown() ? 1 : 0) - (ROLL_LEFT.isDown() ? 1 : 0);
            if (r != 0) {
                Q.rotateZ(-r * ROLL_SPEED * dt * Mth.DEG_TO_RAD).normalize();
                apply(p);
            }
        }
        if (levelling) {
            float[] a = angles(Q);
            if (Math.abs(a[2]) < 0.5f) {
                levelling = false;
                Q.set(of(a[0], a[1], 0));
            } else Q.slerp(of(a[0], a[1], 0), Math.min(1, dt * LEVEL_RATE)).normalize();
            apply(p);
        }
    }

    /** A line at the bottom left while flying: the orientation key and, when free, the roll keys. */
    private static void hint(net.minecraft.client.gui.GuiGraphics g, net.minecraft.client.DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.options.hideGui || mc.screen != null || !flying(p)) return;
        if (Space.is(p.level())) {
            var keys = ROLL_LEFT.getTranslatedKeyMessage().copy().append(" / ").append(ROLL_RIGHT.getTranslatedKeyMessage());
            g.drawString(mc.font, net.minecraft.network.chat.Component.translatable("hud.deep_space.flight.free_on")
                    .append("  ").append(keys), 4, g.guiHeight() - 14, 0xC0D0E0);
            return;
        }
        var text = free
                ? net.minecraft.network.chat.Component.translatable("hud.deep_space.flight.hint_free", TOGGLE.getTranslatedKeyMessage(),
                        ROLL_LEFT.getTranslatedKeyMessage(), ROLL_RIGHT.getTranslatedKeyMessage())
                : net.minecraft.network.chat.Component.translatable("hud.deep_space.flight.hint_classic", TOGGLE.getTranslatedKeyMessage());
        int w = mc.font.width(text);
        int x = 4, y = g.guiHeight() - 14;
        g.fill(x - 2, y - 2, x + w + 2, y + 10, 0x80101418);
        g.drawString(mc.font, text, x, y, 0xC0D0E0);
    }

    private static void camera(ViewportEvent.ComputeCameraAngles e) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || e.getCamera().getEntity() != p) {
            on = levelling = false;
            return;
        }
        if (p.isPassenger() && Space.is(p.level())) {
            var ship = dev.ryanhcode.sable.Sable.HELPER.getContaining(p.level(), p.getVehicle().blockPosition());
            if (ship instanceof dev.ryanhcode.sable.sublevel.ClientSubLevel clientShip) {
                cockpitPilot = p;
                cockpitView = new Quaternionf(clientShip.renderPose().orientation()).mul(of(p.getYRot(), p.getXRot(), 0));
            }
        }
        update(p);
        if (!on && !levelling) return;
        float[] a = angles(Q);
        // (the camera turns this around itself for the third-person front view)
        e.setYaw(a[0]);
        e.setPitch(a[1]);
        e.setRoll(a[2]);
    }
}
