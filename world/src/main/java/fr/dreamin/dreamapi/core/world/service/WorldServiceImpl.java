package fr.dreamin.dreamapi.core.world.service;

import fr.dreamin.dreamapi.api.DreamAPI;
import fr.dreamin.dreamapi.api.services.DreamAutoService;
import fr.dreamin.dreamapi.api.services.DreamService;
import fr.dreamin.dreamapi.api.world.model.WorldDefinition;
import fr.dreamin.dreamapi.api.world.service.WorldService;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

@DreamAutoService(value = WorldService.class)
public final class WorldServiceImpl implements WorldService, DreamService {

  private final Path worldContainer = Bukkit.getWorldContainer().toPath();
  private final Map<String, BukkitRunnable> tempWorlds = new ConcurrentHashMap<>();

  // ###############################################################
  // -------------------------- METHODS ----------------------------
  // ###############################################################

  @Override
  public void resetWorld(@NotNull String worldLabel, @NotNull String templateLabel, @Nullable Consumer<World> callback) {
    final var targetPath = this.worldContainer.resolve(worldLabel);
    final var templatePath = this.worldContainer.resolve("templates").resolve(templateLabel);

    if (!Files.exists(templatePath) || !Files.isDirectory(templatePath)) {
      logError("Template '%s', not found in templates/", templateLabel);
      if (callback != null) callback.accept(null);
      return;
    }

    if (!unloadWorld(worldLabel)) {
      if (callback != null) callback.accept(null);
      return;
    }

    Bukkit.getScheduler().runTaskAsynchronously(DreamAPI.getAPI().plugin(), () -> {
      try {
        deleteDirectory(targetPath);
        copyDirectory(templatePath, targetPath);
      } catch (Exception e) {
        logError("Failed to reset world '%s' from template '%s': %s", worldLabel, templateLabel, e.getMessage());
        if (callback != null) callback.accept(null);
        return;
      }

      loadWorldAsync(worldLabel, callback);
    });
  }

  @Override
  public void cloneWorld(@NotNull String sourceWorldLabel, @NotNull String cloneWorldLabel, @Nullable Consumer<World> callback) {
    final var sourcePath = worldContainer.resolve(sourceWorldLabel);
    final var clonePath = worldContainer.resolve(cloneWorldLabel);

    if (!Files.exists(sourcePath) || !Files.isDirectory(sourcePath)) {
      logError("Cannot clone: source world '%s' does not exist.", sourceWorldLabel);
      if (callback != null) callback.accept(null);
      return;
    }

    final var sourceWorld = Bukkit.getWorld(sourceWorldLabel);
    if (sourceWorld != null)
      sourceWorld.save();

    if (!unloadWorld(cloneWorldLabel)) {
      if (callback != null) callback.accept(null);
      return;
    }

    Bukkit.getScheduler().runTaskAsynchronously(DreamAPI.getAPI().plugin(), () -> {
      try {
        deleteDirectory(clonePath);
        copyDirectory(sourcePath, clonePath);
      } catch (Exception e) {
        logError("Failed to clone world '%s' → '%s': %s", sourceWorldLabel, cloneWorldLabel, e.getMessage());
        if (callback != null) callback.accept(null);
        return;
      }

      loadWorldAsync(cloneWorldLabel, callback);
    });
  }

  @Override
  public void deleteWorld(@NotNull String worldLabel, @Nullable Runnable callback) {
    if (!unloadWorld(worldLabel))
      return;
    final var worldPath = worldContainer.resolve(worldLabel);

    Bukkit.getScheduler().runTaskAsynchronously(DreamAPI.getAPI().plugin(), () -> {
      try {
        deleteDirectory(worldPath);
        logInfo("World '%s' deleted successfully.", worldLabel);
      } catch (IOException e) {
        logError("Failed to delete world '%s': %s", worldLabel, e.getMessage());
      }

      if (callback != null)
        Bukkit.getScheduler().runTask(DreamAPI.getAPI().plugin(), callback);
    });
  }

  @Override
  public void markTemporary(@NotNull String worldLabel, @NotNull Duration duration) {
    cancelAutoDelete(worldLabel);

    final var task = new BukkitRunnable() {
      @Override
      public void run() {
        deleteWorld(worldLabel, () ->
          logInfo("Temporary world '%s' auto-deleted after %d seconds.", worldLabel, duration.toSeconds())
        );
        tempWorlds.remove(worldLabel);
      }
    };

    final var ticks = duration.toSeconds() * 20;
    task.runTaskLater(DreamAPI.getAPI().plugin(), ticks);
    tempWorlds.put(worldLabel, task);

    logInfo("Temporary world '%s' scheduled for deletion in %d seconds.", worldLabel, duration.toSeconds());
  }

  @Override
  public void cancelAutoDelete(@NotNull String worldLabel) {
    final var task = tempWorlds.remove(worldLabel);
    if (task != null) {
      task.cancel();
      logInfo("Cancelled auto-deletion for world '%s'.", worldLabel);
    }
  }

  @Override
  public void extendAutoDelete(@NotNull String worldLabel, @NotNull Duration newDuration) {
    cancelAutoDelete(worldLabel);
    markTemporary(worldLabel, newDuration);
    logInfo("Rescheduled auto-deletion for '%s' in %d seconds.", worldLabel, newDuration.toSeconds());
  }

  @Override
  public boolean isTemporary(@NotNull String worldLabel) {
    return tempWorlds.containsKey(worldLabel);
  }

  @Override
  public void createWorld(@NotNull WorldDefinition definition, @Nullable Consumer<World> callback) {
    if (!unloadWorld(definition.getLabel())) {
      if (callback != null) callback.accept(null);
      return;
    }

    Bukkit.getScheduler().runTaskAsynchronously(DreamAPI.getAPI().plugin(), () -> {
      try {
        deleteDirectory(this.worldContainer.resolve(definition.getLabel()));

        final var creator = new WorldCreator(definition.getLabel());
        creator.environment(definition.getEnvironment());
        creator.type(definition.getType());

        if (definition.getSeed() != null) creator.seed(definition.getSeed());

        final var generatorSettings = definition.getGeneratorSettingsJson();
        if (generatorSettings != null && !generatorSettings.isBlank())
          creator.generatorSettings(generatorSettings);

        creator.generateStructures(definition.isGenerateStructures());

        if (definition.getCustomGenerationName() != null && !definition.getCustomGenerationName().isBlank())
          creator.generator(definition.getCustomGenerationName());

        loadWorldAsync(creator, callback);
      } catch (Exception e) {
        logError("Failed to create world '%s': %s", definition.getLabel(), e.getMessage());
        if (callback != null) callback.accept(null);
      }
    });
  }

  // ###############################################################
  // ----------------------- PRIVATE METHODS -----------------------
  // ###############################################################

  private boolean unloadWorld(final @NotNull String worldLabel) {
    final var world = Bukkit.getWorld(worldLabel);
    if (world == null) return true;

    evacuateWorld(world);

    for (final var entity : world.getEntities())
      if (!(entity instanceof Player))
        entity.remove();

    final var unloaded = Bukkit.unloadWorld(world, false);
    if (unloaded) logInfo("World '%s' unloaded.", worldLabel);
    else logError("Failed to unload world '%s'.", worldLabel);
    return unloaded;
  }

  private void evacuateWorld(final @NotNull World world) {
    final var players = world.getPlayers();
    if (players.isEmpty()) return;

    final var fallbackWorld = Bukkit.getWorlds().stream()
      .filter(w -> !w.equals(world))
      .findFirst()
      .orElse(null);

    if (fallbackWorld == null) {
      logError("Cannot evacuate players from '%s': no alternative world available on the server!", world.getName());
      return;
    }

    final var safeSpawn = fallbackWorld.getSpawnLocation();
    for (final var player : players) {
      player.teleport(safeSpawn);
      logInfo("Evacuated player '%s' from world '%s' to '%s'.", player.getName(), world.getName(), fallbackWorld.getName());
    }
  }

  private void loadWorldAsync(final @NotNull WorldCreator creator, final @Nullable Consumer<World> callback) {
    creator.keepSpawnLoaded(TriState.FALSE);
    Bukkit.getScheduler().runTask(DreamAPI.getAPI().plugin(), () -> {
      final var world = creator.createWorld();
      if (world == null) {
        logError("World '%s' failed to load.", creator.name());
        if (callback != null) callback.accept(null);
        return;
      }
      world.setKeepSpawnInMemory(false);
      logInfo("World '%s' created. Loading spawn chunk asynchronously...", creator.name());
      world.getChunkAtAsync(world.getSpawnLocation()).thenAccept(chunk -> {
        logInfo("Spawn chunk for world '%s' loaded successfully.", world.getName());
        if (callback != null)
          Bukkit.getScheduler().runTask(DreamAPI.getAPI().plugin(), () -> callback.accept(world));
      }).exceptionally(ex -> {
        logError("Failed to load spawn chunk for world '%s': %s", world.getName(), ex.getMessage());
        if (callback != null)
          Bukkit.getScheduler().runTask(DreamAPI.getAPI().plugin(), () -> callback.accept(world));
        return null;
      });
    });
  }

  private void loadWorldAsync(final @NotNull String worldLabel, final @Nullable Consumer<World> callback) {
    loadWorldAsync(WorldCreator.name(worldLabel), callback);
  }

  private void deleteDirectory(@NotNull Path path) throws IOException {
    if (!Files.exists(path)) return;
    try (final var walk = Files.walk(path)) {
      walk.sorted(Comparator.reverseOrder())
        .forEach(p -> {
          try { Files.deleteIfExists(p); }
          catch (IOException e) { logError("Failed to delete file: %s", p); }
        });
    }
  }

  private void copyDirectory(@NotNull Path src, @NotNull Path dest) throws IOException {
    Files.createDirectories(dest);
    try (final var stream = Files.walk(src)) {
      stream.forEach(source -> {
        final var target = dest.resolve(src.relativize(source));
        try {
          if (Files.isDirectory(source)) Files.createDirectories(target);
          else Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { throw new RuntimeException(e); }
      });
    }
  }

  private void logInfo(String msg, Object... args) { DreamAPI.getAPI().getLogger().info(String.format("[WorldService] " + msg, args)); }
  private void logError(String msg, Object... args) { DreamAPI.getAPI().getLogger().severe(String.format("[WorldService] " + msg, args)); }

}
