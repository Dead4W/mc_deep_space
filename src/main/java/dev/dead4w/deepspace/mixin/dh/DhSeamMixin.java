package dev.dead4w.deepspace.mixin.dh;

import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection;
import dev.dead4w.deepspace.client.SeamHorizon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;

@Mixin(value = LodQuadTree.class, remap = false)
public abstract class DhSeamMixin {
    @Inject(method = "populateListWithEnabledRenderSections", at = @At("RETURN"))
    private void deep_space$coverage(ArrayList<LodRenderSection> sections, CallbackInfo ci) {
        SeamHorizon.check(sections);
    }
}
