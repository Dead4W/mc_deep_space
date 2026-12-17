package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Space;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;

import java.util.function.BooleanSupplier;

/**
 * Flying from a planet into space and back shows no "loading terrain" screen: the game goes on drawing, and the
 * planet mesh ({@link PlanetView}) stands in where chunks have not come yet. Both worlds see the planet from the
 * same point in the same frame, so the view carries on unchanged.
 */
public final class SeamlessTransition extends ReceivingLevelScreen {
    private SeamlessTransition(BooleanSupplier ready, Reason reason) {
        super(ready, reason);
    }

    /** Between a planet and space, or between two sectors of space (their names are not known in advance). */
    public static boolean between(@org.jetbrains.annotations.Nullable net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> to,
                                  @org.jetbrains.annotations.Nullable net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> from) {
        if (to == null || from == null) return false;
        if (to != from && Planet.of(to) != null && Planet.of(to) == Planet.of(from)) return true;
        boolean a = Space.is(to), b = Space.is(from);
        return a && b || a && Planet.of(from) != null || b && Planet.of(to) != null;
    }

    public static ReceivingLevelScreen make(BooleanSupplier ready, Reason reason) {
        return new SeamlessTransition(ready, reason);
    }

    @Override
    public void tick() {
        onClose(); // nothing to wait for: the world can be drawn as it streams in
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}
}
