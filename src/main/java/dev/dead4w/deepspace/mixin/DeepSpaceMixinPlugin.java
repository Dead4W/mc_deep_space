package dev.dead4w.deepspace.mixin;

import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Applies mixins into optional mods only when those mods are installed (Sable and DH are required, so all apply). */
public final class DeepSpaceMixinPlugin implements IMixinConfigPlugin {
    private static boolean loaded(String modId) {
        return LoadingModList.get().getModFileById(modId) != null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        // Sodium replaces LevelRenderer.setupRender and its vanilla section grid.
        if (mixinClassName.endsWith(".FastFlightSectionsMixin") || mixinClassName.endsWith(".SeamAfterimageMixin")
                || mixinClassName.endsWith(".SeamSectionsMixin")) return !loaded("sodium");
        if (mixinClassName.endsWith(".JourneyMapBeaconMixin")) return loaded("journeymap");
        if (mixinClassName.contains(".sodium.")) return loaded("sodium");
        if (mixinClassName.contains(".chunky.")) return loaded("chunky");
        if (mixinClassName.contains(".sable.")) return loaded("sable");
        return true;
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String t, ClassNode c, String m, IMixinInfo i) {}
    @Override public void postApply(String t, ClassNode c, String m, IMixinInfo i) {}
}
