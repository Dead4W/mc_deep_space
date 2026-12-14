package dev.dead4w.deepspace.mixin.sable;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.dead4w.deepspace.planet.SpaceGravity;
import dev.dead4w.deepspace.planet.Transfer;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** In space Sable's gravity is 0 (one value per level); each ship is pulled towards the planets here instead. */
@Mixin(value = ServerSubLevel.class, remap = false)
public abstract class SableSpaceGravityMixin {
    @Inject(method = "prePhysicsTick", at = @At("HEAD"))
    private void deep_space$spaceGravity(SubLevelPhysicsSystem system, RigidBodyHandle handle, double dt, CallbackInfo ci) {
        ServerSubLevel self = (ServerSubLevel) (Object) this;
        if (!dev.dead4w.deepspace.planet.Space.is(self.getLevel().dimension()) || handle == null || !handle.isValid()) return;
        Vector3d g = SpaceGravity.at(dev.dead4w.deepspace.planet.Space.toGlobal(self.getLevel().dimension(), self.logicalPose().position()), new Vector3d());
        if (g.lengthSquared() == 0) return;
        handle.addLinearAndAngularVelocity(g.mul(dt), new Vector3d());
    }
}
