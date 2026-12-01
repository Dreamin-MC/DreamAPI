package fr.dreamin.dreamapi.core.particle.model;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public class ParticleShapes {

  // ###############################################################
  // ---------------------- BASIC SHAPES ----------------------------
  // ###############################################################

  /** Simple point (single particle). */
  public static ParticleShape point() {
    final var shape = new PrecomputedParticleShape(1);
    shape.setPoint(0, 0, 0, 0);
    return shape;
  }

  /** Circle in XZ plane. */
  public static ParticleShape circle(final double radius, final int points) {
    final var shape = new PrecomputedParticleShape(points);
    for (var i = 0; i < points; i++) {
      final var angle = 2 * Math.PI * i / points;
      final var x = Math.cos(angle) * radius;
      final var z = Math.sin(angle) * radius;
      shape.setPoint(i, x, 0, z);
    }
    return shape;
  }

  /** Spiral shape going upwards. */
  public static ParticleShape spiral(final double radius, final int turns, final int pointsPerTurn) {
    final var total = turns * pointsPerTurn;
    final var shape = new PrecomputedParticleShape(total);
    for (var i = 0; i < total; i++) {
      final var angle = 2 * Math.PI * i / pointsPerTurn;
      final var y = (i / (double) total) * radius * 2;
      final var x = Math.cos(angle) * radius;
      final var z = Math.sin(angle) * radius;
      shape.setPoint(i, x, y, z);
    }
    return shape;
  }

  /** Line shape (from -radius to +radius). */
  public static ParticleShape line(final double length, final int points) {
    final var shape = new PrecomputedParticleShape(points);
    for (var i = 0; i < points; i++) {
      final var t = (double) i / (points - 1);
      final var offset = (t - 0.5) * length;
      shape.setPoint(i, 0, offset, 0);
    }
    return shape;
  }

  // ###############################################################
  // ----------------------- 3D SHAPES ------------------------------
  // ###############################################################

  /** Sphère pleine (points répartis dans un volume sphérique). */
  public static ParticleShape sphere(final double radius, final int density) {
    final var shape = new PrecomputedParticleShape(density);
    for (var i = 0; i < density; i++) {
      final var phi = Math.random() * Math.PI * 2;
      final var costheta = Math.random() * 2 - 1;
      final var u = Math.random();
      final var r = radius * Math.cbrt(u);
      final var theta = Math.acos(costheta);
      final var x = r * Math.sin(theta) * Math.cos(phi);
      final var y = r * Math.sin(theta) * Math.sin(phi);
      final var z = r * Math.cos(theta);
      shape.setPoint(i, x, y, z);
    }
    return shape;
  }

  /** Sphère vide (points à la surface). */
  public static ParticleShape hollowSphere(final double radius, final int points) {
    final var shape = new PrecomputedParticleShape(points);
    for (var i = 0; i < points; i++) {
      final var theta = Math.acos(2 * Math.random() - 1);
      final var phi = Math.random() * 2 * Math.PI;
      final var x = radius * Math.sin(theta) * Math.cos(phi);
      final var y = radius * Math.sin(theta) * Math.sin(phi);
      final var z = radius * Math.cos(theta);
      shape.setPoint(i, x, y, z);
    }
    return shape;
  }

  /** Cube (points sur les arêtes et faces). */
  public static ParticleShape cube(final double size, final int step) {
    final var vectors = new ArrayList<Vector>();
    final var half = size / 2;
    for (var x = -half; x <= half; x += step) {
      for (var y = -half; y <= half; y += step) {
        for (var z = -half; z <= half; z += step) {
          var faces = 0;
          if (Math.abs(x - half) < 0.01 || Math.abs(x + half) < 0.01) faces++;
          if (Math.abs(y - half) < 0.01 || Math.abs(y + half) < 0.01) faces++;
          if (Math.abs(z - half) < 0.01 || Math.abs(z + half) < 0.01) faces++;
          if (faces >= 2) vectors.add(new Vector(x, y, z));
        }
      }
    }

    final var shape = new PrecomputedParticleShape(vectors.size());
    for (var i = 0; i < vectors.size(); i++) {
      final var v = vectors.get(i);
      shape.setPoint(i, v.getX(), v.getY(), v.getZ());
    }
    return shape;
  }

  /** Donut (anneau 3D façon tore). */
  public static ParticleShape ring3D(final double radius, final double thickness, final int points) {
    final var subPoints = points / 4;
    final var total = points * subPoints;
    final var shape = new PrecomputedParticleShape(total);
    var index = 0;
    for (var i = 0; i < points; i++) {
      final var theta = 2 * Math.PI * i / points;
      for (var j = 0; j < subPoints; j++) {
        final var phi = 2 * Math.PI * j / ((double) subPoints);
        final var x = (radius + thickness * Math.cos(phi)) * Math.cos(theta);
        final var y = thickness * Math.sin(phi);
        final var z = (radius + thickness * Math.cos(phi)) * Math.sin(theta);
        shape.setPoint(index++, x, y, z);
      }
    }
    return shape;
  }

  /** Cœur stylisé (symbole ❤️). */
  public static ParticleShape heart(final double scale, final int points) {
    final var shape = new PrecomputedParticleShape(points);
    for (var i = 0; i < points; i++) {
      final var t = Math.PI - (2 * Math.PI * i / points);
      final var x = 16 * Math.pow(Math.sin(t), 3);
      final var y = 13 * Math.cos(t) - 5 * Math.cos(2 * t)
        - 2 * Math.cos(3 * t) - Math.cos(4 * t);
      shape.setPoint(i, x * scale * 0.05, y * scale * 0.05, 0);
    }
    return shape;
  }

  /** Tornade (spirale verticale). */
  public static ParticleShape tornado(final double height, final double radius, final int turns, final int pointsPerTurn) {
    final var total = turns * pointsPerTurn;
    final var shape = new PrecomputedParticleShape(total);
    for (var i = 0; i < total; i++) {
      final var t = (double) i / total;
      final var angle = t * turns * 2 * Math.PI;
      final var x = Math.cos(angle) * radius * t;
      final var y = height * t;
      final var z = Math.sin(angle) * radius * t;
      shape.setPoint(i, x, y, z);
    }
    return shape;
  }

  // ###############################################################
  // --------------------- PRECOMPUTED SHAPE ------------------------
  // ###############################################################

  private static final class PrecomputedParticleShape implements ParticleShape {
    private final double[] offsets;
    private final List<Vector> cachedVectors;

    private PrecomputedParticleShape(final int pointCount) {
      this.offsets = new double[pointCount * 3];
      this.cachedVectors = new ArrayList<>(pointCount);
    }

    private void setPoint(final int index, final double x, final double y, final double z) {
      this.offsets[index * 3] = x;
      this.offsets[index * 3 + 1] = y;
      this.offsets[index * 3 + 2] = z;
      this.cachedVectors.add(new Vector(x, y, z));
    }

    @Override
    public void render(final @NotNull Particle particle, final @NotNull Location base) {
      final var world = base.getWorld();
      final var bx = base.getX();
      final var by = base.getY();
      final var bz = base.getZ();
      final var opts = ParticleShape.ParticleOptions.defaultOptions();
      for (var i = 0; i < this.offsets.length; i += 3)
        spawn(particle, world, bx + this.offsets[i], by + this.offsets[i + 1], bz + this.offsets[i + 2], opts);
    }

    @Override
    public void render(final @NotNull Location base, final @Nullable ParticleShape.ParticleOptions options) {
      final var world = base.getWorld();
      final var bx = base.getX();
      final var by = base.getY();
      final var bz = base.getZ();
      final var opts = options != null ? options : ParticleShape.ParticleOptions.defaultOptions();
      for (var i = 0; i < this.offsets.length; i += 3)
        spawn(Particle.DUST, world, bx + this.offsets[i], by + this.offsets[i + 1], bz + this.offsets[i + 2], opts);
    }

    @Override
    public @NotNull List<Vector> sample() {
      return new ArrayList<>(this.cachedVectors);
    }
  }

  // ###############################################################
  // --------------------- UTILITY METHOD ---------------------------
  // ###############################################################

  private static void spawn(
    final @NotNull Particle particle,
    final @NotNull World world,
    final double x,
    final double y,
    final double z,
    final @NotNull ParticleShape.ParticleOptions opts
  ) {
    if (particle == Particle.DUST) {
      final var color = opts.color() != null ? opts.color() : Color.WHITE;
      final var dust = new Particle.DustOptions(color, opts.size());
      world.spawnParticle(
        particle,
        x,
        y,
        z,
        opts.count(),
        opts.offset().getX(),
        opts.offset().getY(),
        opts.offset().getZ(),
        0,
        dust
      );
    } else
      world.spawnParticle(
        particle,
        x,
        y,
        z,
        opts.count(),
        opts.offset().getX(),
        opts.offset().getY(),
        opts.offset().getZ(),
        0
      );
  }
}