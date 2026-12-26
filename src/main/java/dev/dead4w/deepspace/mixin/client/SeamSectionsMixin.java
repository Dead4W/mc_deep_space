package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dead4w.deepspace.client.SeamAfterimage;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The grid of a level entered through a seam takes over the sections of the one left. */
@Mixin(ViewArea.class)
public abstract class SeamSectionsMixin {
    @WrapOperation(method = "createSections", at = @At(value = "NEW",
            target = "net/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection"))
    private SectionRenderDispatcher.RenderSection deep_space$reuse(SectionRenderDispatcher dispatcher, int index, int x, int y, int z,
                                                                   Operation<SectionRenderDispatcher.RenderSection> original) {
        var section = SeamAfterimage.reuse(dispatcher, index, x, y, z);
        return section != null ? section : original.call(dispatcher, index, x, y, z);
    }
}
