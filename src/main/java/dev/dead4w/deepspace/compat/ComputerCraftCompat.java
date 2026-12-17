package dev.dead4w.deepspace.compat;

import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.lua.IComputerSystem;
import dan200.computercraft.api.lua.ILuaAPI;
import dan200.computercraft.api.lua.LuaFunction;
import dev.dead4w.deepspace.api.DeepSpaceHooks;
import dev.dead4w.deepspace.planet.Space;
import net.minecraft.world.phys.Vec3;

public final class ComputerCraftCompat {
    private ComputerCraftCompat() {}

    public static void init() {
        ComputerCraftAPI.registerAPIFactory(PositionApi::new);
    }

    public static final class PositionApi implements ILuaAPI {
        private final IComputerSystem computer;

        private PositionApi(IComputerSystem computer) {
            this.computer = computer;
        }

        @Override
        public String[] getNames() {
            return new String[] {"deep_space"};
        }

        /** The computer's display coordinates, or nil outside space. */
        @LuaFunction(mainThread = true)
        public final Object[] getPosition() {
            var level = computer.getLevel();
            if (!Space.is(level)) return null;
            var pos = DeepSpaceHooks.displayPosition(level, Vec3.atCenterOf(computer.getPosition()));
            return new Object[] {pos.x, pos.y, pos.z};
        }
    }
}
