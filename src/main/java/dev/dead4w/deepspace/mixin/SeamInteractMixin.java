package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** A click on an entity across a seam reaches it: in the next level, or far away on the same map. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class SeamInteractMixin {
    @Shadow public ServerPlayer player;
    @Unique private SeamQuery.Frame deep_space$frame;

    @WrapMethod(method = "handleInteract")
    private void deep_space$click(ServerboundInteractPacket packet, Operation<Void> original) {
        var level = player.serverLevel();
        var target = level.getServer().isSameThread() ? packet.getTarget(level) : null;
        var frame = target == null ? null : SeamQuery.between(player, target, 64);
        if (frame == null) original.call(packet);
        else SeamQuery.borrow(target, frame, null, () -> original.call(packet));
        deep_space$frame = null;
    }

    @ModifyExpressionValue(method = "handleInteract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/game/ServerboundInteractPacket;getTarget(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/entity/Entity;"))
    private Entity deep_space$target(Entity here, ServerboundInteractPacket packet) {
        deep_space$frame = null;
        if (here != null) return here;
        var there = SeamQuery.find(player, ((InteractAccessor) packet).deep_space$id());
        if (there != null) deep_space$frame = SeamQuery.between(player, there, 64);
        return deep_space$frame == null ? null : there;
    }

    @ModifyExpressionValue(method = "handleInteract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB deep_space$reach(AABB box) {
        return deep_space$frame == null ? box : deep_space$frame.in(box);
    }
}
