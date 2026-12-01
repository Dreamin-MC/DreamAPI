package fr.dreamin.dreamapi.core.particle.model;

import fr.dreamin.dreamapi.api.util.math.InterpolationType;
import fr.dreamin.dreamapi.core.time.TickTask;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * ParticleAnimation - A task to render a single ParticleShape along a ParticlePath over time.
 * <p>
 * This class handles the animation of a fixed shape moving along a path, with support for
 * looping, reversing, and progressive drawing of the shape.
 */
@Getter
@Accessors(fluent = true)
public final class ParticleAnimation extends TickTask<ParticleAnimation> {

  private final Particle particle;
  private final ParticleShape shape;
  private final ParticlePath path;
  private final int duration;
  private final double speed;
  private final boolean loop;
  private final boolean reverse;
  private final boolean progressiveDraw;
  private final InterpolationType interpolationType;

  private final ParticleShape.ParticleOptions options;

  private List<Location> frames;
  private List<Vector> cachedShapePoints;
  private int index = 0;

  private ParticleAnimation(Builder builder) {
    super(builder);
    this.particle = builder.particle;
    this.shape = builder.shape;
    this.path = builder.path;
    this.duration = builder.duration;
    this.speed = builder.speed;
    this.loop = builder.loop;
    this.reverse = builder.reverse;
    this.progressiveDraw = builder.progressiveDraw;
    this.interpolationType = builder.interpolationType;
    this.options = builder.options;

    // L'interpolationType est appliqué au path uniquement si le path n'est pas ParticlePath.none()
    // Le path est déjà configuré avec son propre easing.
    this.frames = path.generateFrames(duration);
    // Si pas de path, on s'assure d'avoir au moins une frame à la location par défaut
    if (path.equals(ParticlePath.none()) && this.frames.isEmpty()) {
      this.frames = List.of(new Location(null, 0, 0, 0));
    }
  }

  // ###############################################################
  // -------------------------- METHODS ----------------------------
  // ###############################################################

  @Override
  public void onStart() {
    this.index = 0;
    if (frames.isEmpty()) {
      stop();
    }
  }

  @Override
  public void onTick() {
    if (index >= frames.size()) {
      if (this.loop) {
        index = 0;
        if (reverse) swap();
      } else {
        stop();
        return;
      }
    }

    if (index < frames.size()) {
      final var base = frames.get(index);

      if (progressiveDraw) {
        if (this.cachedShapePoints == null)
          this.cachedShapePoints = shape.sample();
        final var shapePoints = this.cachedShapePoints;
        int pointsToDraw;

        var currentCycleIndex = index;
        if (reverse && loop && (current() / duration) % 2 != 0)
          currentCycleIndex = frames.size() - 1 - index;

        var progress = (double) currentCycleIndex / (frames.size() - 1);

        if (progress > 1.0) progress = 1.0;

        pointsToDraw = (int) Math.ceil((double) shapePoints.size() * progress);

        if (currentCycleIndex == frames.size() - 1)
          pointsToDraw = shapePoints.size();

        final var isDust = particle == Particle.DUST && options.color() != null;
        final var dustOptions = isDust
          ? new Particle.DustOptions(
              Color.fromRGB(
                options.color().getRed(),
                options.color().getGreen(),
                options.color().getBlue()
              ),
              options.size()
            )
          : null;
        final var world = base.getWorld();
        final var bx = base.getX();
        final var by = base.getY();
        final var bz = base.getZ();
        final var count = options.count();
        final var offX = options.offset().getX();
        final var offY = options.offset().getY();
        final var offZ = options.offset().getZ();

        for (var i = 0; i < pointsToDraw; i++) {
          final var offset = shapePoints.get(i);
          final var px = bx + offset.getX();
          final var py = by + offset.getY();
          final var pz = bz + offset.getZ();

          if (isDust)
            world.spawnParticle(particle, px, py, pz, count, offX, offY, offZ, 0, dustOptions);
          else
            world.spawnParticle(particle, px, py, pz, count, offX, offY, offZ, 0);
        }

      } else {
        if (particle == Particle.DUST && options.color() != null)
          shape.render(base, options);
        else
          shape.render(particle, base);
      }
      index++;
    }
  }


  /**
   * Starts the animation.
   * <p>
   * The animation will be visible to all players by default.
   */
  public void play() {
    this.start();
  }

  /**
   * Starts the animation for a specific player.
   * @param player The player who will see the particles.
   */
  public void play(@NotNull Player player) {
    this.shape.viewer(player);
    this.start();
  }

  /**
   * Starts the animation for a collection of players.
   * @param players The collection of players who will see the particles.
   */
  public void play(@NotNull Collection<Player> players) {
    players.forEach(this.shape::viewer);
    this.start();
  }

  /**
   * Reverses the order of the path frames for the reverse effect.
   */
  private void swap() {
    if (frames == null || frames.isEmpty()) return;

    Collections.reverse(frames);

    index = 0;
  }

  // ###############################################################
  // --------------------------- BUILDER ---------------------------
  // ###############################################################

  public static Builder create() {
    return new Builder();
  }

  @Getter
  @Accessors(fluent = true)
  public static class Builder extends TickTask.Builder<ParticleAnimation, Builder> {
    private Particle particle = Particle.FLAME;
    private ParticleShape shape = ParticleShapes.point();
    private ParticleShape.ParticleOptions options = ParticleShape.ParticleOptions.defaultOptions();
    private ParticlePath path = ParticlePath.none();
    private int duration = 40;
    private double speed = 1;
    private boolean loop = false;
    private boolean reverse = false;
    private boolean progressiveDraw = false;
    private InterpolationType interpolationType = InterpolationType.LINEAR;


    public Builder particle(Particle particle) { this.particle = particle; return this; }
    public Builder shape(ParticleShape shape) { this.shape = shape; return this; }
    public Builder path(ParticlePath path) { this.path = path; return this; }
    public Builder options(ParticleShape.ParticleOptions options) { this.options = options; return this; }
    public Builder duration(int ticks) { this.duration = ticks; return this; }
    public Builder speed(double speed) { this.speed = speed; return this; }
    public Builder loop(boolean loop) { this.loop = loop; return this; }
    public Builder reverse(boolean reverse) { this.reverse = reverse; return this; }
    public Builder progressiveDraw(boolean progressiveDraw) { this.progressiveDraw = progressiveDraw; return this; }
    public Builder interpolation(InterpolationType type) { this.interpolationType = type; return this; }


    @Override
    public ParticleAnimation build() {
      // Configure TickTask properties
      var tickInterval = (long) (1 / this.speed);
      if (tickInterval < 1) tickInterval = 1;
      this.every(tickInterval);

      if (!this.loop) {
        this.limit(this.duration);
        this.autoStop(true);
      }

      return new ParticleAnimation(this);
    }
  }
}