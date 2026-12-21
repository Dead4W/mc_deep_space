package dev.dead4w.deepspace.mixin.sable;

import dev.dead4w.deepspace.sable.PreciseTrack;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.IdentityHashMap;
import java.util.Map;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Rapier keeps positions in single precision and rounds them every internal step: half a million blocks out a
 * ship moves up to half a block a tick off its own velocity, in steps, and drifts from anything that integrates
 * it exactly (players, other ships). Measured with one ship at ~2 000 m/s: 0.45 blocks/tick off at 460 000 from
 * the sector centre, 0.01 at 18 000.
 * <p>
 * So each body's position is carried in double here and advanced by the velocity Rapier ends the step with (it
 * integrates semi-implicitly, as Rapier does); the native body is put back on it, so the rounding never adds up.
 * A pose further off than rounding can explain (a teleport, a hard impact) is taken as Rapier gives it.
 */
@Mixin(value = RapierPhysicsPipeline.class, remap = false)
public abstract class SablePrecisePoseMixin {
    @Unique private final Map<PhysicsPipelineBody, PreciseTrack> deep_space$tracks = new IdentityHashMap<>();
    @Unique private long deep_space$step;
    @Unique private double deep_space$timeStep;
    @Unique private boolean deep_space$correcting;
    @Unique private final Vector3d deep_space$velocity = new Vector3d();

    @Inject(method = "physicsTick", at = @At("HEAD"))
    private void deep_space$step(double timeStep, CallbackInfo ci) {
        deep_space$step++;
        deep_space$timeStep = timeStep;
    }

    @Inject(method = "readPose", at = @At("RETURN"))
    private void deep_space$precise(ServerSubLevel subLevel, Pose3d dest, CallbackInfoReturnable<Pose3d> cir) {
        Vector3d raw = dest.position();
        PreciseTrack track = deep_space$tracks.get(subLevel);
        if (track == null) {
            track = new PreciseTrack();
            track.position.set(raw);
            track.step = deep_space$step;
            deep_space$tracks.put(subLevel, track);
            return;
        }
        if (track.step == deep_space$step) {
            // Read again within the same step: already advanced.
            raw.set(track.position);
            return;
        }
        boolean consecutive = track.step == deep_space$step - 1;
        track.step = deep_space$step;
        if (!consecutive) {
            track.position.set(raw);
            return;
        }
        Vector3d v = ((RapierPhysicsPipeline) (Object) this).getLinearVelocity(subLevel, deep_space$velocity);
        Vector3d predicted = new Vector3d(v).mul(deep_space$timeStep).add(track.position);
        double far = Math.max(Math.abs(predicted.x), Math.max(Math.abs(predicted.y), Math.abs(predicted.z)));
        double tolerance = Math.max(1e-3, 32 * Math.ulp((float) far));
        if (!predicted.isFinite() || predicted.distanceSquared(raw) > tolerance * tolerance) {
            track.position.set(raw);
            return;
        }
        track.position.set(predicted);
        if (!predicted.equals(raw)) {
            Quaterniondc orientation = dest.orientation();
            deep_space$correcting = true;
            try {
                ((RapierPhysicsPipeline) (Object) this).teleport(subLevel, predicted, orientation);
            } finally {
                deep_space$correcting = false;
            }
        }
        raw.set(predicted);
    }

    @Inject(method = "teleport", at = @At("HEAD"))
    private void deep_space$teleported(PhysicsPipelineBody body, Vector3dc position, Quaterniondc orientation, CallbackInfo ci) {
        if (deep_space$correcting) return;
        PreciseTrack track = deep_space$tracks.get(body);
        if (track != null) {
            track.position.set(position);
            track.step = deep_space$step;
        }
    }

    @Inject(method = "remove(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;)V", at = @At("HEAD"))
    private void deep_space$removed(ServerSubLevel subLevel, CallbackInfo ci) {
        deep_space$tracks.remove(subLevel);
    }
}
