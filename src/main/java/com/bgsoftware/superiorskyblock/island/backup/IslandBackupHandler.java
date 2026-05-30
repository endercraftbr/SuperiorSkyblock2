package com.bgsoftware.superiorskyblock.island.backup;

import com.bgsoftware.superiorskyblock.SuperiorSkyblockPlugin;
import com.bgsoftware.superiorskyblock.api.island.Island;
import com.bgsoftware.superiorskyblock.core.ChunkPosition;
import com.bgsoftware.superiorskyblock.core.SBlockOffset;
import com.bgsoftware.superiorskyblock.core.ServerVersion;
import com.bgsoftware.superiorskyblock.core.threads.BukkitExecutor;
import com.bgsoftware.superiorskyblock.nms.world.ChunkReader;
import com.bgsoftware.superiorskyblock.tag.CompoundTag;
import com.bgsoftware.superiorskyblock.tag.FloatTag;
import com.bgsoftware.superiorskyblock.tag.IntTag;
import com.bgsoftware.superiorskyblock.tag.ListTag;
import com.bgsoftware.superiorskyblock.tag.StringTag;
import com.bgsoftware.superiorskyblock.tag.Tag;
import com.bgsoftware.superiorskyblock.world.WorldReader;
import com.bgsoftware.superiorskyblock.world.chunk.ChunkLoadReason;
import com.bgsoftware.superiorskyblock.world.schematic.SchematicBuilder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.EntityType;

import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

/**
 * Saves an island region as a `.schematic` file before chunks are wiped on disband.
 * Format mirrors {@link com.bgsoftware.superiorskyblock.world.schematic.SchematicsManagerImpl}
 * so backups can be pasted via /is admin paste. Backups are NOT registered in the
 * schematics container — they live outside the public schematic list.
 */
public class IslandBackupHandler {

    private static final SimpleDateFormat TIMESTAMP_FORMAT = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss");

    private final SuperiorSkyblockPlugin plugin;

    public IslandBackupHandler(SuperiorSkyblockPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Captures the island's region to a `.schematic` file, then runs onComplete.
     * Always invokes onComplete on the main thread, even on failure or when disabled,
     * so callers can safely chain chunk-reset on top of this without risk of dropping the call.
     */
    public void saveBackup(Island island, Runnable onComplete) {
        if (!plugin.getSettings().isIslandBackupEnabled()) {
            onComplete.run();
            return;
        }

        Location pos1 = island.getMinimum();
        Location pos2 = island.getMaximum();

        if (pos1 == null || pos2 == null || pos1.getWorld() == null) {
            plugin.getLogger().warning("Skipping island backup for " + island.getUniqueId() +
                    ": island bounds or world unavailable.");
            onComplete.run();
            return;
        }

        String backupName;
        try {
            backupName = buildBackupName(island);
        } catch (Throwable error) {
            plugin.getLogger().warning("Skipping island backup for " + island.getUniqueId() +
                    ": failed to build backup name (" + error.getMessage() + ").");
            onComplete.run();
            return;
        }

        try {
            captureRegion(pos1, pos2, backupName, onComplete);
        } catch (Throwable error) {
            plugin.getLogger().warning("Failed to start island backup for " + island.getUniqueId() +
                    ": " + error.getMessage());
            onComplete.run();
        }
    }

    private void captureRegion(Location pos1, Location pos2, String backupName, Runnable onComplete) {
        World world = pos1.getWorld();

        int minBlockX = Math.min(pos1.getBlockX(), pos2.getBlockX());
        int minBlockY = Math.min(pos1.getBlockY(), pos2.getBlockY());
        int minBlockZ = Math.min(pos1.getBlockZ(), pos2.getBlockZ());

        int maxBlockX = Math.max(pos1.getBlockX(), pos2.getBlockX());
        int maxBlockY = Math.max(pos1.getBlockY(), pos2.getBlockY());
        int maxBlockZ = Math.max(pos1.getBlockZ(), pos2.getBlockZ());

        int xSize = maxBlockX - minBlockX;
        int ySize = maxBlockY - minBlockY;
        int zSize = maxBlockZ - minBlockZ;

        WorldReader worldReader = new WorldReader(world, ChunkLoadReason.SCHEMATIC_SAVE);

        int minChunkX = minBlockX >> 4;
        int minChunkZ = minBlockZ >> 4;
        int maxChunkX = maxBlockX >> 4;
        int maxChunkZ = maxBlockZ >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; ++chunkX) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; ++chunkZ) {
                worldReader.prepareChunk(ChunkPosition.of(world, chunkX, chunkZ));
            }
        }

        worldReader.finish(() -> {
            try {
                List<Tag<?>> entities = new ArrayList<>();
                List<Tag<?>> blocks = new ArrayList<>();

                for (int x = minBlockX; x <= maxBlockX; ++x) {
                    for (int z = minBlockZ; z <= maxBlockZ; ++z) {
                        ChunkReader chunkReader = worldReader.getChunkReader(x, z);

                        int offsetBlockX = x - minBlockX;
                        int offsetBlockZ = z - minBlockZ;

                        int chunkBlockX = x & 0xF;
                        int chunkBlockZ = z & 0xF;

                        for (int chunkBlockY = minBlockY; chunkBlockY <= maxBlockY; ++chunkBlockY) {
                            Material blockType = chunkReader.getType(chunkBlockX, chunkBlockY, chunkBlockZ);
                            if (blockType == Material.AIR)
                                continue;

                            short blockData = chunkReader.getData(chunkBlockX, chunkBlockY, chunkBlockZ);
                            CompoundTag blockStates = chunkReader.readBlockStates(chunkBlockX, chunkBlockY, chunkBlockZ);
                            byte[] lightLevels = chunkReader.getLightLevels(chunkBlockX, chunkBlockY, chunkBlockZ);
                            CompoundTag tileEntity = chunkReader.getTileEntity(chunkBlockX, chunkBlockY, chunkBlockZ);

                            int offsetBlockY = chunkBlockY - minBlockY;

                            blocks.add(new SchematicBuilder()
                                    .withBlockOffset(SBlockOffset.fromOffsets(offsetBlockX, offsetBlockY, offsetBlockZ))
                                    .withBlockType(blockType, blockData)
                                    .withStates(blockStates)
                                    .withLightLevels(lightLevels)
                                    .withTileEntity(tileEntity)
                                    .build()
                            );
                        }
                    }
                }

                int finalMinBlockX = minBlockX;
                int finalMinBlockY = minBlockY;
                int finalMinBlockZ = minBlockZ;
                for (int x = minChunkX; x <= maxChunkX; ++x) {
                    for (int z = minChunkZ; z <= maxChunkZ; ++z) {
                        ChunkReader chunkReader = worldReader.getChunkReader(x << 4, z << 4);
                        if (chunkReader != null) {
                            chunkReader.forEachEntity((entityType, entityTag, location) -> {
                                if (entityType != EntityType.PLAYER &&
                                        location.getBlockX() >= finalMinBlockX && location.getBlockX() <= maxBlockX &&
                                        location.getBlockY() >= finalMinBlockY && location.getBlockY() <= maxBlockY &&
                                        location.getBlockZ() >= finalMinBlockZ && location.getBlockZ() <= maxBlockZ) {
                                    location.subtract(finalMinBlockX, finalMinBlockY, finalMinBlockZ);
                                    entities.add(new SchematicBuilder().applyEntity(entityType, entityTag, location).build());
                                }
                            });
                        }
                    }
                }

                Map<String, Tag<?>> compoundValue = new HashMap<>();
                compoundValue.put("xSize", IntTag.of(xSize));
                compoundValue.put("ySize", IntTag.of(ySize));
                compoundValue.put("zSize", IntTag.of(zSize));
                compoundValue.put("blocks", ListTag.of(blocks, CompoundTag.class));
                compoundValue.put("entities", ListTag.of(entities, CompoundTag.class));
                compoundValue.put("offsetX", IntTag.of(0));
                compoundValue.put("offsetY", IntTag.of(0));
                compoundValue.put("offsetZ", IntTag.of(0));
                compoundValue.put("yaw", FloatTag.of(0F));
                compoundValue.put("pitch", FloatTag.of(0F));
                compoundValue.put("version", StringTag.of(ServerVersion.getBukkitVersion()));
                if (!ServerVersion.isLegacy())
                    compoundValue.put("minecraftDataVersion", IntTag.of(plugin.getNMSAlgorithms().getDataVersion()));

                CompoundTag schematicTag = CompoundTag.of(compoundValue);
                writeBackupFile(backupName, schematicTag);
            } catch (Throwable error) {
                plugin.getLogger().warning("Failed to write island backup '" + backupName + "': " + error.getMessage());
            } finally {
                BukkitExecutor.sync(onComplete);
            }
        });
    }

    private void writeBackupFile(String backupName, CompoundTag schematicTag) throws IOException {
        File folder = new File(plugin.getDataFolder(), plugin.getSettings().getIslandBackupDirectory());
        if (!folder.exists() && !folder.mkdirs()) {
            throw new IOException("Could not create backup folder: " + folder.getAbsolutePath());
        }

        File file = new File(folder, backupName + ".schematic");
        if (file.exists() && !file.delete()) {
            throw new IOException("Could not overwrite existing backup file: " + file.getAbsolutePath());
        }
        if (!file.createNewFile()) {
            throw new IOException("Could not create backup file: " + file.getAbsolutePath());
        }

        try (DataOutputStream writer = new DataOutputStream(new GZIPOutputStream(java.nio.file.Files.newOutputStream(file.toPath())))) {
            schematicTag.write(writer);
        }

        plugin.getLogger().info("Saved island backup: " + file.getName());
    }

    private static String buildBackupName(Island island) {
        UUID islandId = island.getUniqueId();
        String ownerName = island.getOwner() == null ? "unknown" : island.getOwner().getName();
        if (ownerName == null) ownerName = "unknown";
        ownerName = ownerName.replaceAll("[^A-Za-z0-9_-]", "_");
        if (ownerName.isEmpty()) ownerName = "unknown";

        String timestamp;
        synchronized (TIMESTAMP_FORMAT) {
            timestamp = TIMESTAMP_FORMAT.format(new Date());
        }
        return ownerName + "_" + islandId + "_" + timestamp;
    }

}
