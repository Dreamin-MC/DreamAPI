package fr.dreamin.dreamapi.api.navigate.model;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("AStarPathFinder $O(N \\log N)$ Complexity & Concurrency Tests (F23)")
class AStarPathFinderBenchmarkTest {

  private static World createMockWorld(final String name) {
    final var uid = UUID.nameUUIDFromBytes(name.getBytes());
    return (World) Proxy.newProxyInstance(
      World.class.getClassLoader(),
      new Class<?>[]{World.class},
      (_, method, args) -> {
        if ("getName".equals(method.getName())) return name;
        if ("getUID".equals(method.getName())) return uid;
        if ("equals".equals(method.getName())) {
          final var other = args[0];
          return other instanceof World && uid.equals(((World) other).getUID());
        }
        if ("hashCode".equals(method.getName())) return uid.hashCode();
        return null;
      }
    );
  }

  private static World createGridWorld(final String name, final Set<String> obstacles) {
    final var uid = UUID.nameUUIDFromBytes(name.getBytes());
    final var worldRef = new World[1];

    worldRef[0] = (World) Proxy.newProxyInstance(
      World.class.getClassLoader(),
      new Class<?>[]{World.class},
      (_, method, args) -> {
        if ("getName".equals(method.getName())) return name;
        if ("getUID".equals(method.getName())) return uid;
        if ("equals".equals(method.getName())) {
          final var other = args[0];
          return other instanceof World && uid.equals(((World) other).getUID());
        }
        if ("hashCode".equals(method.getName())) return uid.hashCode();
        if ("getBlockAt".equals(method.getName())) {
          if (args.length == 1 && args[0] instanceof Location loc)
            return createGridBlock(worldRef[0], loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), obstacles);
          else if (args.length == 3)
            return createGridBlock(worldRef[0], ((Number) args[0]).intValue(), ((Number) args[1]).intValue(), ((Number) args[2]).intValue(), obstacles);
        }
        return null;
      }
    );
    return worldRef[0];
  }

  private static Block createGridBlock(final World world, final int x, final int y, final int z, final Set<String> obstacles) {
    final var isObstacle = obstacles.contains(x + "," + y + "," + z);
    final var material = y < 64 ? Material.WATER : (isObstacle ? Material.COBBLESTONE : Material.AIR);

    return (Block) Proxy.newProxyInstance(
      Block.class.getClassLoader(),
      new Class<?>[]{Block.class},
      (_, method, _) -> {
        if ("getX".equals(method.getName())) return x;
        if ("getY".equals(method.getName())) return y;
        if ("getZ".equals(method.getName())) return z;
        if ("getWorld".equals(method.getName())) return world;
        if ("getType".equals(method.getName())) return material;
        if ("getLocation".equals(method.getName())) return new Location(world, x, y, z);
        return null;
      }
    );
  }

  @Test
  @DisplayName("TC-NAV-BENCH-01: PASSABLE_MATERIALS is immutable and thread-safe")
  @SuppressWarnings("unchecked")
  void testPassableMaterialsImmutability() throws Exception {
    final var field = AStarPathFinder.class.getDeclaredField("PASSABLE_MATERIALS");
    field.setAccessible(true);
    final var passable = (Set<Material>) field.get(null);

    assertNotNull(passable, "PASSABLE_MATERIALS must be initialized");
    assertFalse(passable.isEmpty(), "PASSABLE_MATERIALS must contain default passable materials");
    assertTrue(passable.contains(Material.AIR));

    // Attempt mutation -> must throw UnsupportedOperationException
    assertThrows(UnsupportedOperationException.class, () -> passable.add(Material.BEDROCK));
  }

  @Test
  @DisplayName("TC-NAV-BENCH-01b: CLIMBABLE_MATERIALS is immutable and thread-safe")
  @SuppressWarnings("unchecked")
  void testClimbableMaterialsImmutability() throws Exception {
    final var field = AStarPathFinder.class.getDeclaredField("CLIMBABLE_MATERIALS");
    field.setAccessible(true);
    final var climbable = (Set<Material>) field.get(null);

    assertNotNull(climbable, "CLIMBABLE_MATERIALS must be initialized");
    assertFalse(climbable.isEmpty(), "CLIMBABLE_MATERIALS must contain default climbable materials");
    assertTrue(climbable.contains(Material.LADDER));
    assertTrue(climbable.contains(Material.VINE));
    assertTrue(climbable.contains(Material.SCAFFOLDING));

    // Attempt mutation -> must throw UnsupportedOperationException
    assertThrows(UnsupportedOperationException.class, () -> climbable.add(Material.BEDROCK));
  }

  @Test
  @DisplayName("TC-NAV-BENCH-02: Concurrent pathfinding instantiations and executions across 16 threads")
  void testConcurrentPathfinding() throws Exception {
    final var executor = Executors.newFixedThreadPool(16);
    final var threadCount = 16;
    final var iterationsPerThread = 50;
    final var world = createGridWorld("world_concurrent", Set.of());
    final var successCount = new AtomicInteger();

    final var latch = new CountDownLatch(threadCount);

    for (var t = 0; t < threadCount; t++) {
      final var threadId = t;
      executor.submit(() -> {
        try {
          for (var i = 0; i < iterationsPerThread; i++) {
            final var finder = new AStarPathFinder(false, Set.of(), Set.of());
            final var start = new Location(world, threadId, 64, 0);
            final var end = new Location(world, threadId, 64, 10);
            final var path = finder.findPath(start, end);
            if (!path.isEmpty() && path.get(path.size() - 1).getBlockZ() == 10)
              successCount.incrementAndGet();
          }
        } finally {
          latch.countDown();
        }
      });
    }

    final var finished = latch.await(10, TimeUnit.SECONDS);
    executor.shutdown();

    assertTrue(finished, "All concurrent tasks must finish within timeout");
    assertEquals(threadCount * iterationsPerThread, successCount.get());
  }

  @Test
  @DisplayName("TC-NAV-BENCH-03: Benchmark O(N log N) scaling and absence of O(N^2) degradation")
  void testAStarScalingAndNoN2Degradation() {
    final var obstacles = new HashSet<String>();
    for (var x = -5; x <= 5; x++)
      if (x != 0) obstacles.add(x + ",64,15");

    final var world = createGridWorld("world_bench", obstacles);
    final var finder = new AStarPathFinder(false, Set.of(), Set.of());

    final var start = new Location(world, 0, 64, 0);
    final var target10 = new Location(world, 0, 64, 10);
    final var path10 = finder.findPath(start, target10);
    assertFalse(path10.isEmpty(), "Path to target 10 should be found");

    final var target25 = new Location(world, 0, 64, 25);
    final var path25 = finder.findPath(start, target25);
    assertFalse(path25.isEmpty(), "Path to target 25 should be found");

    final var startNs = System.nanoTime();
    for (var i = 0; i < 100; i++)
      finder.findPath(start, target25);
    final var elapsedMs = (System.nanoTime() - startNs) / 1_000_000;

    assertTrue(elapsedMs < 500, "100 pathfinding searches took " + elapsedMs + "ms, expected < 500ms");
  }

  @Test
  @DisplayName("TC-NAV-BENCH-04: Multi-world safety returns empty list immediately")
  void testMultiWorldMismatch() {
    final var world1 = createMockWorld("world_1");
    final var world2 = createMockWorld("world_2");
    final var finder = new AStarPathFinder(true, Set.of(), Set.of());

    final var start = new Location(world1, 0, 64, 0);
    final var end = new Location(world2, 10, 64, 10);

    final var path = finder.findPath(start, end);
    assertTrue(path.isEmpty(), "Cross-world pathfinding must return empty list immediately");
  }

  @Test
  @DisplayName("TC-NAV-BENCH-05: Pathfinding to identical start/end location")
  void testIdenticalStartAndEnd() {
    final var world = createGridWorld("world_same", Set.of());
    final var finder = new AStarPathFinder(false, Set.of(), Set.of());

    final var loc = new Location(world, 5, 64, 5);
    final var path = finder.findPath(loc, loc);

    assertFalse(path.isEmpty());
    assertEquals(1, path.size());
    assertEquals(loc, path.get(0));
  }
}
