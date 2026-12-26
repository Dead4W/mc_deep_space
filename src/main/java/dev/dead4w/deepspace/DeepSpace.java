package dev.dead4w.deepspace;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import dev.dead4w.deepspace.network.PlanetRequestPayload;
import dev.dead4w.deepspace.network.PlanetTilePayload;
import dev.dead4w.deepspace.network.PoleTurnPayload;
import dev.dead4w.deepspace.network.ShipExitPayload;
import dev.dead4w.deepspace.network.ShipVelocityPayload;
import dev.dead4w.deepspace.network.ShipResyncPayload;
import dev.dead4w.deepspace.sable.ShipProximity;
import dev.dead4w.deepspace.planet.LatitudeBiomeSource;
import dev.dead4w.deepspace.planet.MarsTerrain;
import dev.dead4w.deepspace.planet.MoonTerrain;
import dev.dead4w.deepspace.planet.PlanetTiles;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

/**
 * Deep Space: planets wrapped onto spheres, a seamless real-scale solar system in sectors, asteroids as Sable
 * sub-levels, local day and night, the sky, the loading screen, and far terrain for Distant Horizons.
 */
@Mod(DeepSpace.MOD_ID)
public final class DeepSpace {
    public static final String MOD_ID = "deep_space";
    public static final Logger LOG = LogUtils.getLogger();

    private static final DeferredRegister<MapCodec<? extends DensityFunction>> DENSITY =
            DeferredRegister.create(Registries.DENSITY_FUNCTION_TYPE, MOD_ID);
    private static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, MOD_ID);

    static {
        DENSITY.register("moon_terrain", () -> MoonTerrain.MAP_CODEC);
        DENSITY.register("mars_terrain", () -> MarsTerrain.MAP_CODEC);
        BIOME_SOURCES.register("latitude", () -> LatitudeBiomeSource.CODEC);
    }

    public DeepSpace(IEventBus modBus, net.neoforged.fml.ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.COMMON, DeepSpaceConfig.SPEC);
        DENSITY.register(modBus);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) -> {
                    if (dev.dead4w.deepspace.planet.Space.is(event.getEntity().level())) event.getEntity().resetFallDistance();
                });
        BIOME_SOURCES.register(modBus);
        modBus.addListener(DeepSpace::payloads);
        dev.dead4w.deepspace.dh.DhCompat.init();
        if (ModList.get().isLoaded("computercraft")) dev.dead4w.deepspace.compat.ComputerCraftCompat.init();
        if (FMLEnvironment.dist.isClient()) dev.dead4w.deepspace.client.DeepSpaceClient.init(modBus);
    }

    private static void payloads(RegisterPayloadHandlersEvent e) {
        e.registrar("1")
                .playToClient(dev.dead4w.deepspace.network.SeamMobsPayload.TYPE, dev.dead4w.deepspace.network.SeamMobsPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.SeamEntities.receive(p))
                .playToClient(dev.dead4w.deepspace.network.InteriorViewPayload.TYPE, dev.dead4w.deepspace.network.InteriorViewPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.InteriorView.receive(p))
                .playToServer(PlanetRequestPayload.TYPE, PlanetRequestPayload.CODEC, (p, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer sp)
                        PlanetTiles.request(sp, ResourceKey.create(Registries.DIMENSION, p.dim()), p.tiles());
                })
                .playToClient(PlanetTilePayload.TYPE, PlanetTilePayload.CODEC, (p, ctx) -> {
                    if (FMLEnvironment.dist.isClient()) dev.dead4w.deepspace.client.PlanetView.receive(p);
                })
                .playToClient(dev.dead4w.deepspace.network.VoidChunkPayload.TYPE, dev.dead4w.deepspace.network.VoidChunkPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.VoidChunksClient.receive(p))
                .playToServer(ShipResyncPayload.TYPE, ShipResyncPayload.CODEC, (p, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer sp) ShipProximity.resync(sp, p.ship());
                })
                .playToClient(ShipVelocityPayload.TYPE, ShipVelocityPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.ShipFrame.velocity(ctx.player(), p))
                .playToClient(ShipExitPayload.TYPE, ShipExitPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.ShipFrame.exit(ctx.player(), p))
                .playToClient(dev.dead4w.deepspace.network.ShipBoardPayload.TYPE, dev.dead4w.deepspace.network.ShipBoardPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.ShipBoardingClient.receive(p))
                .playToServer(dev.dead4w.deepspace.network.ShipBoardAckPayload.TYPE, dev.dead4w.deepspace.network.ShipBoardAckPayload.CODEC, (p, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer sp) dev.dead4w.deepspace.sable.ShipBoarding.confirmed(sp, p.seq());
                })
                .playBidirectional(dev.dead4w.deepspace.network.PlayerTiltPayload.TYPE, dev.dead4w.deepspace.network.PlayerTiltPayload.CODEC, (p, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer sp) PlayerTilts.receive(sp, p);
                    else dev.dead4w.deepspace.client.FreeLookModel.receive(p);
                })
                .playToClient(PoleTurnPayload.TYPE, PoleTurnPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.PoleTurn.next(p))
                .playToClient(dev.dead4w.deepspace.network.PlayerMotionPayload.TYPE, dev.dead4w.deepspace.network.PlayerMotionPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.ShipFrame.motion(ctx.player(), p))
                .playToClient(dev.dead4w.deepspace.network.ShipRenamedPayload.TYPE, dev.dead4w.deepspace.network.ShipRenamedPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.ShipFrame.renamed(p))
                .playToClient(dev.dead4w.deepspace.network.ShipGhostPayload.TYPE, dev.dead4w.deepspace.network.ShipGhostPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.ShipGhosts.add(p))
                .playToClient(dev.dead4w.deepspace.network.ShipGhostPosesPayload.TYPE, dev.dead4w.deepspace.network.ShipGhostPosesPayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.ShipGhosts.poses(p))
                .playToClient(dev.dead4w.deepspace.network.ShipGhostRemovePayload.TYPE, dev.dead4w.deepspace.network.ShipGhostRemovePayload.CODEC,
                        (p, ctx) -> dev.dead4w.deepspace.client.ShipGhosts.remove(p));
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
