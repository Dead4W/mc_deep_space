package dev.dead4w.deepspace.sable;

import org.joml.Vector3d;

/** A body's position carried in double precision across Rapier steps (see SablePrecisePoseMixin). */
public final class PreciseTrack {
    public final Vector3d position = new Vector3d();
    public long step;
}
