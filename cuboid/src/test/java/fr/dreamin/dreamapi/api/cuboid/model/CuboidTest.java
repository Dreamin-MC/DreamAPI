package fr.dreamin.dreamapi.api.cuboid.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Cuboid Decoupling & Geometry Tests")
class CuboidTest {

  @Test
  @DisplayName("TC-CUB-01: Pure POJO constructor does not throw NPE or require Bukkit server")
  void testCuboidConstructorDecoupling() {
    assertDoesNotThrow(() -> {
      final var cuboid = new Cuboid(null, null);
      assertNull(cuboid.getLocA());
      assertNull(cuboid.getLocB());
      assertEquals(0, cuboid.getVolume());
      assertTrue(cuboid.getBlocks().isEmpty());
    });
  }

  @Test
  @DisplayName("TC-CUB-02: forEachCoordinate visits correct number of coordinates")
  void testForEachCoordinate() {
    // When locA and locB are null, forEachCoordinate should safely do nothing
    final var cuboid = new Cuboid(null, null);
    final var count = new AtomicInteger();
    cuboid.forEachCoordinate((x, y, z) -> count.incrementAndGet());
    assertEquals(0, count.get());
  }
}
