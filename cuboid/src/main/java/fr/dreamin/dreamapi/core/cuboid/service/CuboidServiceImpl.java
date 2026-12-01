package fr.dreamin.dreamapi.core.cuboid.service;

import fr.dreamin.dreamapi.api.DreamAPI;
import fr.dreamin.dreamapi.api.annotations.Inject;
import fr.dreamin.dreamapi.api.cuboid.model.Cuboid;
import fr.dreamin.dreamapi.api.cuboid.service.CuboidService;
import fr.dreamin.dreamapi.api.services.DreamAutoService;
import fr.dreamin.dreamapi.api.services.DreamService;
import fr.dreamin.dreamapi.core.cuboid.event.*;
import io.papermc.paper.event.entity.EntityMoveEvent;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import lombok.RequiredArgsConstructor;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Implementation of the CuboidService interface for managing Cuboid objects with spatial chunk indexing.
 *
 * @author Dreamin
 * @since 1.0.0
 */
@Inject
@RequiredArgsConstructor
@DreamAutoService(value = CuboidService.class)
public final class CuboidServiceImpl implements CuboidService, DreamService, Listener {

  private static final int MAX_INDEXABLE_CHUNKS = 10_000;

  private final @NotNull Plugin plugin;

  private final @NotNull Set<Cuboid> cuboids = ConcurrentHashMap.newKeySet();
  private final @NotNull Set<Cuboid> largeCuboids = ConcurrentHashMap.newKeySet();
  private final @NotNull Map<UUID, Long2ObjectOpenHashMap<List<Cuboid>>> chunkIndex = new ConcurrentHashMap<>();
  private final @NotNull Map<UUID, Set<Cuboid>> playerCuboids = new ConcurrentHashMap<>();

  // ###############################################################
  // -------------------------- METHODS ----------------------------
  // ###############################################################

  @Override
  public void onClose() {
    clear();
  }

  // ##############################################################
  // ---------------------- SERVICE METHODS -----------------------
  // ##############################################################

  @Override
  public void register(final @NotNull Cuboid cuboid) {
    if (this.cuboids.add(cuboid))
      indexCuboid(cuboid);
  }

  @Override
  public void unregister(final @NotNull Cuboid cuboid) {
    if (this.cuboids.remove(cuboid))
      deindexCuboid(cuboid);
  }

  @Override
  public void clear() {
    this.cuboids.clear();
    this.largeCuboids.clear();
    synchronized (this.chunkIndex) {
      this.chunkIndex.clear();
    }
    this.playerCuboids.clear();
  }

  @Override
  public @NotNull Set<Cuboid> getCuboids() {
    return Set.copyOf(this.cuboids);
  }

  @Override
  public @NotNull Set<Cuboid> getCuboidsOf(final @NotNull UUID uuid) {
    final var set = this.playerCuboids.get(uuid);
    return set == null ? Set.of() : Set.copyOf(set);
  }

  private void indexCuboid(final @NotNull Cuboid cuboid) {
    final var locA = cuboid.getLocA();
    final var locB = cuboid.getLocB();
    if (locA == null || locB == null || locA.getWorld() == null || !locA.getWorld().equals(locB.getWorld())) return;

    final var minChunkX = Math.min(locA.getBlockX(), locB.getBlockX()) >> 4;
    final var maxChunkX = Math.max(locA.getBlockX(), locB.getBlockX()) >> 4;
    final var minChunkZ = Math.min(locA.getBlockZ(), locB.getBlockZ()) >> 4;
    final var maxChunkZ = Math.max(locA.getBlockZ(), locB.getBlockZ()) >> 4;

    final var chunkSpanX = (long) maxChunkX - minChunkX + 1;
    final var chunkSpanZ = (long) maxChunkZ - minChunkZ + 1;
    final var totalChunks = chunkSpanX * chunkSpanZ;

    if (totalChunks > MAX_INDEXABLE_CHUNKS) {
      this.largeCuboids.add(cuboid);
      return;
    }

    final var worldUID = locA.getWorld().getUID();
    synchronized (this.chunkIndex) {
      final var worldIndex = this.chunkIndex.computeIfAbsent(worldUID, _ -> new Long2ObjectOpenHashMap<>());
      for (var cx = minChunkX; cx <= maxChunkX; cx++)
        for (var cz = minChunkZ; cz <= maxChunkZ; cz++)
          worldIndex.computeIfAbsent(Chunk.getChunkKey(cx, cz), _ -> new ArrayList<>()).add(cuboid);
    }
  }

  private void deindexCuboid(final @NotNull Cuboid cuboid) {
    final var locA = cuboid.getLocA();
    final var locB = cuboid.getLocB();
    if (locA == null || locB == null || locA.getWorld() == null || !locA.getWorld().equals(locB.getWorld())) return;

    final var minChunkX = Math.min(locA.getBlockX(), locB.getBlockX()) >> 4;
    final var maxChunkX = Math.max(locA.getBlockX(), locB.getBlockX()) >> 4;
    final var minChunkZ = Math.min(locA.getBlockZ(), locB.getBlockZ()) >> 4;
    final var maxChunkZ = Math.max(locA.getBlockZ(), locB.getBlockZ()) >> 4;

    final var chunkSpanX = (long) maxChunkX - minChunkX + 1;
    final var chunkSpanZ = (long) maxChunkZ - minChunkZ + 1;
    final var totalChunks = chunkSpanX * chunkSpanZ;

    if (totalChunks > MAX_INDEXABLE_CHUNKS) {
      this.largeCuboids.remove(cuboid);
      return;
    }

    final var worldUID = locA.getWorld().getUID();
    synchronized (this.chunkIndex) {
      final var worldIndex = this.chunkIndex.get(worldUID);
      if (worldIndex == null) return;

      for (var cx = minChunkX; cx <= maxChunkX; cx++) {
        for (var cz = minChunkZ; cz <= maxChunkZ; cz++) {
          final var key = Chunk.getChunkKey(cx, cz);
          final var list = worldIndex.get(key);
          if (list != null) {
            list.remove(cuboid);
            if (list.isEmpty()) worldIndex.remove(key);
          }
        }
      }
      if (worldIndex.isEmpty()) this.chunkIndex.remove(worldUID);
    }
  }

  // ###############################################################
  // ---------------------- LISTENER METHODS -----------------------
  // ###############################################################

  @EventHandler
  private void onPlayerMove(final @NotNull PlayerMoveEvent event) {
    handleMovement(event.getPlayer(), event.getFrom(), event.getTo(), event);
  }

  @EventHandler
  private void onPlayerTeleport(final @NotNull PlayerTeleportEvent event) {
    handleMovement(event.getPlayer(), event.getFrom(), event.getTo(), event);
  }

  @EventHandler
  private void onEntityMove(final @NotNull EntityMoveEvent event) {
    handleMovement(event.getEntity(), event.getFrom(), event.getTo(), event);
  }

  @EventHandler
  private void onEntityTeleport(final @NotNull EntityTeleportEvent event) {
    final var to = event.getTo();
    if (to != null) handleMovement(event.getEntity(), event.getFrom(), to, event);
  }

  @EventHandler
  private void onPlayerQuit(final @NotNull PlayerQuitEvent event) {
    this.playerCuboids.remove(event.getPlayer().getUniqueId());
  }

  @EventHandler
  private void onEntityRemove(final @NotNull EntityRemoveEvent event) {
    this.playerCuboids.remove(event.getEntity().getUniqueId());
  }

  // ###############################################################
  // ----------------------- PRIVATE METHODS -----------------------
  // ###############################################################

  private void handleMovement(
    final @NotNull Entity entity,
    final @NotNull Location from,
    final @NotNull Location to,
    final @NotNull Cancellable event
  ) {
    if (from.getBlockX() == to.getBlockX() &&
        from.getBlockY() == to.getBlockY() &&
        from.getBlockZ() == to.getBlockZ())
      return;

    final var uuid = entity.getUniqueId();
    final var currentCuboids = this.playerCuboids.computeIfAbsent(uuid, _ -> ConcurrentHashMap.newKeySet());

    // 1. Leave checks: test only cuboids the entity is CURRENTLY inside
    if (!currentCuboids.isEmpty()) {
      final var it = currentCuboids.iterator();
      while (it.hasNext()) {
        final var cuboid = it.next();
        final var locA = cuboid.getLocA();
        final var left = locA == null || locA.getWorld() == null ||
            !to.getWorld().equals(locA.getWorld()) ||
            !cuboid.isLocationIn(to);

        if (left) {
          final var leaveEvent = getCuboidLeaveEvent(entity, cuboid, from, to);
          if (DreamAPI.getAPI().callEvent(leaveEvent).isCancelled())
            event.setCancelled(true);
          else
            it.remove();
        }
      }
    }

    // 2. Enter checks: test cuboids mapped to destination chunk + unindexed large cuboids
    if (to.getWorld() != null) {
      List<Cuboid> chunkCandidates = null;
      synchronized (this.chunkIndex) {
        final var worldIndex = this.chunkIndex.get(to.getWorld().getUID());
        if (worldIndex != null) {
          final var rawList = worldIndex.get(Chunk.getChunkKey(to));
          if (rawList != null && !rawList.isEmpty())
            chunkCandidates = new ArrayList<>(rawList);
        }
      }

      if (chunkCandidates != null) {
        for (var i = 0; i < chunkCandidates.size(); i++) {
          final var cuboid = chunkCandidates.get(i);
          if (!currentCuboids.contains(cuboid) && cuboid.isLocationIn(to)) {
            final var enterEvent = getCuboidEnterEvent(entity, cuboid, from, to);
            if (DreamAPI.getAPI().callEvent(enterEvent).isCancelled())
              event.setCancelled(true);
            else
              currentCuboids.add(cuboid);
          }
        }
      }

      if (!this.largeCuboids.isEmpty()) {
        for (final var cuboid : this.largeCuboids) {
          final var locA = cuboid.getLocA();
          if (locA != null && to.getWorld().equals(locA.getWorld()) &&
              !currentCuboids.contains(cuboid) && cuboid.isLocationIn(to)) {
            final var enterEvent = getCuboidEnterEvent(entity, cuboid, from, to);
            if (DreamAPI.getAPI().callEvent(enterEvent).isCancelled())
              event.setCancelled(true);
            else
              currentCuboids.add(cuboid);
          }
        }
      }
    }
  }

  private CuboidEntityEnterEvent getCuboidEnterEvent(
    final @NotNull Entity entity,
    final @NotNull Cuboid cuboid,
    final @NotNull Location from,
    final @NotNull Location to
  ) {
    if (entity instanceof Player player)
      return new CuboidPlayerEnterEvent(player, cuboid, from, to);
    else if (entity instanceof Mannequin mannequin)
      return new CuboidMannequinEnterEvent(mannequin, cuboid, from, to);
    else
      return new CuboidEntityEnterEvent(entity, cuboid, from, to);
  }

  private CuboidEntityLeaveEvent getCuboidLeaveEvent(
    final @NotNull Entity entity,
    final @NotNull Cuboid cuboid,
    final @NotNull Location from,
    final @NotNull Location to
  ) {
    if (entity instanceof Player player)
      return new CuboidPlayerLeaveEvent(player, cuboid, from, to);
    else if (entity instanceof Mannequin mannequin)
      return new CuboidMannequinLeaveEvent(mannequin, cuboid, from, to);
    else
      return new CuboidEntityLeaveEvent(entity, cuboid, from, to);
  }

}
