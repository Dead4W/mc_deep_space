package dev.dead4w.deepspace.client;

/** A renderer that can put its terrain aside across a seam (mixin/sodium). */
public interface SeamKeeper {
    void deep_space$detach();
    /** Put aside for another level. */
    void deep_space$leave();
    void deep_space$drop();
}
