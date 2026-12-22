package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.dead4w.deepspace.planet.Space;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

public final class FlightControls {
    public static final KeyMapping DAMPENERS = new KeyMapping("key.deep_space.flight.dampeners",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, "key.categories.deep_space.flight");
    public static final double ACCEL = 0.05, DAMP_STOP = 0.8, DAMP_MOVING = 0.93, MAX_FREE = 2.5;

    /** A suit mod can own the state on the server and report its resource limits here. */
    public interface Suit {
        boolean powered(LocalPlayer player);
        boolean dampeners();
        void toggleJetpack(LocalPlayer player);
        void toggleDampeners(LocalPlayer player);
        default boolean descend() { return false; }
    }

    private static boolean jet, damp = true;
    private static Suit suit = new Suit() {
        public boolean powered(LocalPlayer p) { return jet && Space.is(p.level()); }
        public boolean dampeners() { return damp; }
        public void toggleJetpack(LocalPlayer p) {
            if (Space.is(p.level())) show(p, "hud.deep_space.flight.jetpack", jet = !jet);
        }
        public void toggleDampeners(LocalPlayer p) {
            if (Space.is(p.level())) show(p, DAMPENERS.getName(), damp = !damp);
        }
        private void show(LocalPlayer p, String key, boolean enabled) {
            p.displayClientMessage(Component.translatable(key).append(" ").append(Component.translatable(
                    enabled ? "options.on" : "options.off")), true);
        }
    };
    private static LocalPlayer owner;
    private static boolean held;
    private static int window;

    private FlightControls() {}

    public static void setSuit(Suit provider) {
        suit = provider;
    }

    static void init(IEventBus bus) {
        bus.addListener((RegisterKeyMappingsEvent e) -> e.register(DAMPENERS));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Pre e) -> tick());
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        boolean down = mc.options.keyJump.isDown();
        if (owner != p) {
            owner = p;
            jet = false;
            damp = true;
            held = down;
            window = 0;
        }
        // Passengers share Z with the cockpit. Leave its clicks for the ship controller.
        if (p != null && !p.isPassenger()) {
            while (DAMPENERS.consumeClick()) if (mc.screen == null) suit.toggleDampeners(p);
        }
        // Vanilla owns double jump for players with flight abilities.
        if (p == null || mc.screen != null || mc.isPaused() || p.isPassenger() || p.isFallFlying()
                || p.isSpectator() || p.getAbilities().mayfly) {
            window = 0;
        } else if (down && !held) {
            if (window > 0) {
                window = 0;
                suit.toggleJetpack(p);
            } else window = 7;
        } else if (window > 0) window--;
        held = down;
    }

    public static boolean jetpackActive(LocalPlayer p) {
        return !p.getAbilities().flying && !p.isPassenger() && !p.isFallFlying()
                && !p.isSpectator() && suit.powered(p);
    }

    public static boolean dampeners() { return suit.dampeners(); }

    /** Wanted thrust direction (length ≤ 1): forward along the view, strafe, up / down along the world's up. */
    public static Vec3 thrust(LocalPlayer p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return Vec3.ZERO;
        var o = mc.options;
        double f = (o.keyUp.isDown() ? 1 : 0) - (o.keyDown.isDown() ? 1 : 0);
        double s = (o.keyLeft.isDown() ? 1 : 0) - (o.keyRight.isDown() ? 1 : 0);
        boolean descend = o.keyShift.isDown();
        if (dev.dead4w.deepspace.client.ShipFrame.ignoreDescent(p, descend)) descend = false;
        double u = (o.keyJump.isDown() ? 1 : 0) - (descend || suit.descend() ? 1 : 0);
        Vec3 d;
        if (FreeLook.on()) // along the view's own axes, as in SE
            d = FreeLook.forward().scale(f).add(FreeLook.left().scale(s)).add(FreeLook.up().scale(u));
        else {
            double yaw = Math.toRadians(p.getYRot());
            Vec3 look = p.getViewVector(1);
            Vec3 left = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
            d = look.scale(f).add(left.scale(s)).add(0, u, 0);
        }
        double l = d.length();
        return l > 1 ? d.scale(1 / l) : d;
    }
}
