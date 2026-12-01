package fr.dreamin.dreamapi.api.cuboid.model;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Cuboid Pure Unit & Decoupling Stress Tests (F18)")
class CuboidDecouplingStressTest {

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
        if ("getBlockAt".equals(method.getName())) {
          final var x = (int) args[0];
          final var y = (int) args[1];
          final var z = (int) args[2];
          return createMockBlock(x, y, z);
        }
        return null;
      }
    );
  }

  private static Block createMockBlock(final int x, final int y, final int z) {
    return (Block) Proxy.newProxyInstance(
      Block.class.getClassLoader(),
      new Class<?>[]{Block.class},
      (_, method, _) -> {
        if ("getX".equals(method.getName())) return x;
        if ("getY".equals(method.getName())) return y;
        if ("getZ".equals(method.getName())) return z;
        return null;
      }
    );
  }

  @Test
  @DisplayName("TC-CUB-STRESS-01: Instantiate Cuboid with real locations in pure headless test without DreamAPI")
  void testDecoupledInstantiationWithRealLocations() {
    final var world = createMockWorld("world_test");
    final var locA = new Location(world, 10, 20, 30);
    final var locB = new Location(world, 15, 25, 35);

    assertDoesNotThrow(() -> {
      final var cuboid = new Cuboid(locA, locB);
      assertNotNull(cuboid.getLocA());
      assertNotNull(cuboid.getLocB());
      assertEquals(216, cuboid.getVolume());
      assertNotNull(cuboid.getCenter());
      assertNotNull(cuboid.getCenterXZ());
      assertEquals(12.5, cuboid.getCenter().getX(), 0.001);
      assertEquals(22.5, cuboid.getCenter().getY(), 0.001);
      assertEquals(32.5, cuboid.getCenter().getZ(), 0.001);
    });
  }

  @Test
  @DisplayName("TC-CUB-STRESS-02: Volume and center calculation with inverted coordinates")
  void testVolumeWithInvertedCoordinates() {
    final var world = createMockWorld("world_test");
    final var locA = new Location(world, 20, 30, 40);
    final var locB = new Location(world, 10, 20, 30);

    final var cuboid = new Cuboid(locA, locB);
    assertEquals(11 * 11 * 11, cuboid.getVolume());
  }

  @Test
  @DisplayName("TC-CUB-STRESS-03: forEachCoordinate and forEachBlock traverse exact 3D coordinates")
  void testForEachCoordinateAndForEachBlock() {
    final var world = createMockWorld("world_test");
    final var locA = new Location(world, 1, 1, 1);
    final var locB = new Location(world, 3, 3, 3);
    final var cuboid = new Cuboid(locA, locB);

    final var coordCount = new AtomicInteger();
    cuboid.forEachCoordinate((x, y, z) -> {
      assertTrue(x >= 1 && x <= 3);
      assertTrue(y >= 1 && y <= 3);
      assertTrue(z >= 1 && z <= 3);
      coordCount.incrementAndGet();
    });
    assertEquals(27, coordCount.get());

    final var visitedBlocks = new ArrayList<Block>();
    cuboid.forEachBlock(visitedBlocks::add);
    assertEquals(27, visitedBlocks.size());
    assertEquals(27, cuboid.getBlocks().size());
  }

  @Test
  @DisplayName("TC-CUB-STRESS-04: Multi-world safety - returns null center and empty blocks when worlds mismatch")
  void testDifferentWorldsSafety() {
    final var world1 = createMockWorld("world_1");
    final var world2 = createMockWorld("world_2");
    final var locA = new Location(world1, 0, 0, 0);
    final var locB = new Location(world2, 10, 10, 10);
    final var cuboid = new Cuboid(locA, locB);

    assertNull(cuboid.getCenter());
    assertNull(cuboid.getCenterXZ());

    final var count = new AtomicInteger();
    cuboid.forEachBlock(_ -> count.incrementAndGet());
    assertEquals(0, count.get());
    assertTrue(cuboid.getBlocks().isEmpty());
  }

  @Test
  @DisplayName("TC-CUB-STRESS-05: Stress test forEachCoordinate with 100,000 blocks")
  void testStressForEachCoordinateLargeCuboid() {
    final var world = createMockWorld("world_test");
    final var locA = new Location(world, 0, 0, 0);
    final var locB = new Location(world, 99, 9, 99); // 100 x 10 x 100 = 100,000 blocks
    final var cuboid = new Cuboid(locA, locB);

    assertEquals(100_000, cuboid.getVolume());

    final var count = new AtomicInteger();
    final var start = System.nanoTime();
    cuboid.forEachCoordinate((_, _, _) -> count.incrementAndGet());
    final var elapsedMs = (System.nanoTime() - start) / 1_000_000;

    assertEquals(100_000, count.get());
    assertTrue(elapsedMs < 100, "100k coordinate iteration took " + elapsedMs + "ms, expected < 100ms");
  }
}
