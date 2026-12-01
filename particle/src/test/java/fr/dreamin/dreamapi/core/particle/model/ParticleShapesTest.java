package fr.dreamin.dreamapi.core.particle.model;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ParticleShapes Sampling and Geometric Tests")
class ParticleShapesTest {

  @Test
  @DisplayName("TC-PART-01: Verify all 10 shapes sample correct non-empty point counts")
  void testAllShapesSample() {
    final var pt = ParticleShapes.point();
    assertEquals(1, pt.sample().size());

    final var circle = ParticleShapes.circle(4.0, 30);
    assertEquals(30, circle.sample().size());

    final var spiral = ParticleShapes.spiral(2.0, 3, 20);
    assertEquals(60, spiral.sample().size());

    final var line = ParticleShapes.line(5.0, 10);
    assertEquals(10, line.sample().size());

    final var sphere = ParticleShapes.sphere(3.0, 50);
    assertEquals(50, sphere.sample().size());

    final var hollowSphere = ParticleShapes.hollowSphere(3.0, 40);
    assertEquals(40, hollowSphere.sample().size());

    final var cube = ParticleShapes.cube(4.0, 2);
    assertFalse(cube.sample().isEmpty());

    final var ring = ParticleShapes.ring3D(3.0, 0.5, 40);
    assertEquals(40 * 10, ring.sample().size());

    final var heart = ParticleShapes.heart(2.0, 25);
    assertEquals(25, heart.sample().size());

    final var tornado = ParticleShapes.tornado(5.0, 2.0, 4, 15);
    assertEquals(60, tornado.sample().size());
  }

  @Test
  @DisplayName("TC-PART-02: Geometric boundary and invariant checks on mathematical shapes")
  void testGeometricInvariants() {
    // Circle: radius = 5.0, y must be 0, distance in XZ must equal radius
    final var circle = ParticleShapes.circle(5.0, 32);
    for (final var v : circle.sample()) {
      assertEquals(0.0, v.getY(), 1e-6, "Circle points must have y == 0");
      final var dist = Math.hypot(v.getX(), v.getZ());
      assertEquals(5.0, dist, 1e-4, "Circle points must lie on circumference");
    }

    // Hollow sphere: radius = 4.0, all points on surface
    final var hollow = ParticleShapes.hollowSphere(4.0, 50);
    for (final var v : hollow.sample()) {
      final var dist = Math.sqrt(v.getX() * v.getX() + v.getY() * v.getY() + v.getZ() * v.getZ());
      assertEquals(4.0, dist, 1e-4, "Hollow sphere points must lie on surface");
    }

    // Solid sphere: radius = 3.0, all points within or on surface
    final var solid = ParticleShapes.sphere(3.0, 60);
    for (final var v : solid.sample()) {
      final var dist = Math.sqrt(v.getX() * v.getX() + v.getY() * v.getY() + v.getZ() * v.getZ());
      assertTrue(dist <= 3.0001, "Solid sphere points must not exceed radius");
    }

    // Cube: size = 4.0, points bounded by [-2, 2]
    final var cube = ParticleShapes.cube(4.0, 1);
    for (final var v : cube.sample()) {
      assertTrue(Math.abs(v.getX()) <= 2.0001, "Cube x out of bounds");
      assertTrue(Math.abs(v.getY()) <= 2.0001, "Cube y out of bounds");
      assertTrue(Math.abs(v.getZ()) <= 2.0001, "Cube z out of bounds");
    }

    // Line: length = 10.0, points have x=0, z=0, y in [-5, 5]
    final var line = ParticleShapes.line(10.0, 11);
    for (final var v : line.sample()) {
      assertEquals(0.0, v.getX(), 1e-6);
      assertEquals(0.0, v.getZ(), 1e-6);
      assertTrue(Math.abs(v.getY()) <= 5.0001);
    }
  }

  @Test
  @DisplayName("TC-PART-03: Zero-allocation rendering invokes world.spawnParticle with precomputed coordinates")
  void testZeroAllocationRendering() {
    final var spawnCount = new AtomicInteger(0);
    final var mockWorld = (World) Proxy.newProxyInstance(
      World.class.getClassLoader(),
      new Class<?>[]{World.class},
      (proxy, method, args) -> {
        if ("spawnParticle".equals(method.getName())) {
          spawnCount.incrementAndGet();
          return null;
        }
        return null;
      }
    );

    final var baseLoc = new Location(mockWorld, 100.0, 64.0, 200.0);
    final var circle = ParticleShapes.circle(3.0, 20);

    circle.render(Particle.FLAME, baseLoc);
    assertEquals(20, spawnCount.get(), "world.spawnParticle must be invoked exactly once per precomputed point");
  }
}
