package com.bgsoftware.superiorskyblock.player.algorithm;

import com.bgsoftware.superiorskyblock.SuperiorSkyblockPlugin;
import com.bgsoftware.superiorskyblock.api.island.Island;
import com.bgsoftware.superiorskyblock.api.player.algorithm.PlayerTeleportAlgorithm;
import com.bgsoftware.superiorskyblock.api.world.Dimension;
import com.bgsoftware.superiorskyblock.core.IslandWorlds;
import com.bgsoftware.superiorskyblock.core.logging.Debug;
import com.bgsoftware.superiorskyblock.core.logging.Log;
import com.bgsoftware.superiorskyblock.core.threads.BukkitExecutor;
import com.bgsoftware.superiorskyblock.world.Dimensions;
import com.bgsoftware.superiorskyblock.world.EntityTeleports;
import com.google.common.base.Preconditions;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;

public class DefaultPlayerTeleportAlgorithm implements PlayerTeleportAlgorithm {

    private static final SuperiorSkyblockPlugin plugin = SuperiorSkyblockPlugin.getPlugin();

    private static final DefaultPlayerTeleportAlgorithm INSTANCE = new DefaultPlayerTeleportAlgorithm();

    private DefaultPlayerTeleportAlgorithm() {

    }

    public static DefaultPlayerTeleportAlgorithm getInstance() {
        return INSTANCE;
    }

    @Override
    public CompletableFuture<Boolean> teleport(Player player, Location location) {
        CompletableFuture<Boolean> completableFuture = new CompletableFuture<>();
        EntityTeleports.teleport(player, location, completableFuture::complete);
        return completableFuture;
    }

    @Override
    public CompletableFuture<Boolean> teleport(Player player, Island island) {
        return this.teleport(player, island, plugin.getSettings().getWorlds().getDefaultWorldDimension());
    }

    @Override
    public CompletableFuture<Boolean> teleport(Player player, Island island, Dimension dimension) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        IslandWorlds.accessIslandWorldAsync(island, dimension, true, islandWorldResult -> {
            islandWorldResult.ifRight(result::completeExceptionally).ifLeft(world ->
                    teleportInternal(player, island, dimension, result));
        });
        return result;
    }

    @Override
    @Deprecated
    public CompletableFuture<Boolean> teleport(Player player, Island island, World.Environment environment) {
        return teleport(player, island, Dimensions.fromEnvironment(environment));
    }

    public void teleportInternal(Player player, Island island, Dimension dimension, CompletableFuture<Boolean> result) {
        Location homeLocation = island.getIslandHome(dimension);

        Preconditions.checkNotNull(homeLocation, "Cannot find a suitable home location for island " +
                island.getUniqueId());

        Log.debug(Debug.TELEPORT_PLAYER, player.getName(), island.getOwner().getName(), dimension);

        EntityTeleports.findIslandSafeLocation(island, dimension).whenComplete((safeSpot, error) -> {
            if (error != null) {
                Log.debugResult(Debug.TELEPORT_PLAYER, "Teleport Location", null);
                result.completeExceptionally(error);
            } else if (safeSpot == null) {
                Log.debugResult(Debug.TELEPORT_PLAYER, "Teleport Location", null);
                emptyIslandFallback(player, island, dimension, homeLocation, result);
            } else {
                Log.debugResult(Debug.TELEPORT_PLAYER, "Teleport Location", safeSpot);
                teleport(player, safeSpot).whenComplete((teleport, teleportError) -> {
                    if (teleportError != null) {
                        Log.debugResult(Debug.TELEPORT_PLAYER, "Teleport Result", false);
                        result.completeExceptionally(teleportError);
                    } else {
                        Log.debugResult(Debug.TELEPORT_PLAYER, "Teleport Result", true);
                        result.complete(teleport);
                    }
                });
            }
        });
    }

    // Endercraft fallback: if the island has no safe block at all (e.g. OneBlock
    // player destroyed the single block), place STONE at the island center so
    // the player can always teleport home instead of failing silently.
    private void emptyIslandFallback(Player player, Island island, Dimension dimension,
                                     Location homeLocation, CompletableFuture<Boolean> result) {
        Log.warn("Island of ", island.getOwner().getName(),
                " has no safe teleport location in dimension ", dimension.getName(),
                " — placing STONE fallback at island center.");

        Location centerLoc = island.getCenter(dimension);
        World centerWorld = centerLoc.getWorld();
        int minHeight = plugin.getNMSWorld().getMinHeight(centerWorld);
        int groundY = Math.max(minHeight, centerLoc.getBlockY() - 1);

        Location fallbackGround = new Location(centerWorld,
                centerLoc.getBlockX(), groundY, centerLoc.getBlockZ());
        Location fallbackTeleport = new Location(centerWorld,
                fallbackGround.getBlockX() + 0.5, groundY + 1.0, fallbackGround.getBlockZ() + 0.5,
                homeLocation.getYaw(), homeLocation.getPitch());

        BukkitExecutor.sync(() -> {
            try {
                fallbackGround.getBlock().setType(Material.STONE, true);
            } catch (Throwable ex) {
                result.completeExceptionally(ex);
                return;
            }
            teleport(player, fallbackTeleport).whenComplete((teleport, teleportError) -> {
                if (teleportError != null) {
                    Log.debugResult(Debug.TELEPORT_PLAYER, "Teleport Result", false);
                    result.completeExceptionally(teleportError);
                } else {
                    Log.debugResult(Debug.TELEPORT_PLAYER, "Teleport Result", true);
                    result.complete(teleport);
                }
            });
        });
    }

}
