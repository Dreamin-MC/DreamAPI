package fr.dreamin.dreamapi.core.cuboid.service;

import fr.dreamin.dreamapi.api.DreamAPI;
import fr.dreamin.dreamapi.api.cuboid.model.Cuboid;
import fr.dreamin.dreamapi.core.cuboid.event.CuboidPlayerEnterEvent;
import fr.dreamin.dreamapi.core.cuboid.event.CuboidPlayerLeaveEvent;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.kyori.adventure.text.Component;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Cuboid Spatial Chunk Indexing & Movement Invariants Tests (F17)")
class CuboidSpatialIndexStressTest {

  private CuboidServiceImpl service;
  private DreamAPI.IApiProvider originalProvider;
  private final List<Event> firedEvents = new ArrayList<>();
  private boolean cancelFiredEvents = false;

  @BeforeEach
  void setUp() throws Exception {
    this.firedEvents.clear();
    this.cancelFiredEvents = false;

    final var providerField = DreamAPI.class.getDeclaredField("provider");
    providerField.setAccessible(true);
    this.originalProvider = (DreamAPI.IApiProvider) providerField.get(null);

    final var testProvider = new DreamAPI.IApiProvider() {
      @Override
      @SuppressWarnings("unchecked")
      public <T extends Event> T callEvent(final T event) {
        firedEvents.add(event);
        if (cancelFiredEvents && event instanceof Cancellable cancellable)
          cancellable.setCancelled(true);
        return event;
      }

      @Override
      public <T> T getService(final Class<T> serviceClass) {
        return null;
      }

      @Override
      public Plugin plugin() {
        return null;
      }

      @Override
      public Logger getLogger() {
        return Logger.getGlobal();
      }
    };

    providerField.set(null, testProvider);
    final var mockPlugin = createMockPlugin();
    this.service = new CuboidServiceImpl(mockPlugin);
  }

  private static Plugin createMockPlugin() {
    return (Plugin) Proxy.newProxyInstance(
      Plugin.class.getClassLoader(),
      new Class<?>[]{Plugin.class},
      (_, method, _) -> {
        if ("getName".equals(method.getName())) return "MockPlugin";
        return null;
      }
    );
  }

  @AfterEach
  void tearDown() throws Exception {
    final var providerField = DreamAPI.class.getDeclaredField("provider");
    providerField.setAccessible(true);
    providerField.set(null, this.originalProvider);
  }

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

  private static Player createMockPlayer(final UUID uuid, final String name, final World world) {
    return (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (_, method, args) -> {
        if ("getUniqueId".equals(method.getName())) return uuid;
        if ("getName".equals(method.getName())) return name;
        if ("getWorld".equals(method.getName())) return world;
        if ("equals".equals(method.getName())) {
          final var other = args[0];
          return other instanceof Player && uuid.equals(((Player) other).getUniqueId());
        }
        if ("hashCode".equals(method.getName())) return uuid.hashCode();
        return null;
      }
    );
  }

  private static Entity createMockEntity(final UUID uuid, final World world) {
    return (Entity) Proxy.newProxyInstance(
      Entity.class.getClassLoader(),
      new Class<?>[]{Entity.class},
      (_, method, args) -> {
        if ("getUniqueId".equals(method.getName())) return uuid;
        if ("getWorld".equals(method.getName())) return world;
        if ("equals".equals(method.getName())) {
          final var other = args[0];
          return other instanceof Entity && uuid.equals(((Entity) other).getUniqueId());
        }
        if ("hashCode".equals(method.getName())) return uuid.hashCode();
        return null;
      }
    );
  }

  @Test
  @DisplayName("TC-CUB-IDX-01: Cuboid spanning multiple chunks indexes across all corresponding chunk keys")
  @SuppressWarnings("unchecked")
  void testMultiChunkRegistrationAndDeindexing() throws Exception {
    final var world = createMockWorld("world_main");
    // Spans blocks x: 0..47 (chunks 0, 1, 2) and z: 0..31 (chunks 0, 1) -> 6 chunks
    final var locA = new Location(world, 0, 64, 0);
    final var locB = new Location(world, 47, 64, 31);
    final var cuboid = new Cuboid(locA, locB);

    this.service.register(cuboid);
    assertTrue(this.service.getCuboids().contains(cuboid));

    final var chunkIndexField = CuboidServiceImpl.class.getDeclaredField("chunkIndex");
    chunkIndexField.setAccessible(true);
    final var chunkIndex = (Map<UUID, Long2ObjectOpenHashMap<List<Cuboid>>>) chunkIndexField.get(this.service);

    final var worldIndex = chunkIndex.get(world.getUID());
    assertNotNull(worldIndex, "World index must exist for registered world");

    // Verify all 6 chunks contain this cuboid
    for (var cx = 0; cx <= 2; cx++) {
      for (var cz = 0; cz <= 1; cz++) {
        final var key = Chunk.getChunkKey(cx, cz);
        final var list = worldIndex.get(key);
        assertNotNull(list, "Chunk (" + cx + "," + cz + ") must be indexed");
        assertTrue(list.contains(cuboid), "Chunk (" + cx + "," + cz + ") must contain the cuboid");
      }
    }

    // Verify chunks outside the bounds do NOT contain the cuboid
    assertNull(worldIndex.get(Chunk.getChunkKey(3, 0)));
    assertNull(worldIndex.get(Chunk.getChunkKey(0, 2)));

    // Unregister and verify clean deindexation
    this.service.unregister(cuboid);
    assertFalse(this.service.getCuboids().contains(cuboid));
    assertFalse(chunkIndex.containsKey(world.getUID()), "World index must be completely removed when empty");
  }

  @Test
  @DisplayName("TC-CUB-IDX-02: Stress benchmark registration and chunk lookup of 2,000 cuboids")
  void testStressBenchmarkRegistration() {
    final var world = createMockWorld("world_stress");
    final var cuboidList = new ArrayList<Cuboid>(2000);

    for (var i = 0; i < 2000; i++) {
      final var minX = (i % 50) * 16;
      final var minZ = (i / 50) * 16;
      final var cuboid = new Cuboid(
        new Location(world, minX, 0, minZ),
        new Location(world, minX + 31, 255, minZ + 31) // Spans 4 chunks each
      );
      cuboidList.add(cuboid);
    }

    final var startReg = System.nanoTime();
    for (final var cuboid : cuboidList)
      this.service.register(cuboid);
    final var elapsedRegMs = (System.nanoTime() - startReg) / 1_000_000;

    assertEquals(2000, this.service.getCuboids().size());
    assertTrue(elapsedRegMs < 200, "Registration of 2,000 cuboids took " + elapsedRegMs + "ms, expected < 200ms");

    // Unregister all
    final var startUnreg = System.nanoTime();
    for (final var cuboid : cuboidList)
      this.service.unregister(cuboid);
    final var elapsedUnregMs = (System.nanoTime() - startUnreg) / 1_000_000;

    assertEquals(0, this.service.getCuboids().size());
    assertTrue(elapsedUnregMs < 200, "Unregistration of 2,000 cuboids took " + elapsedUnregMs + "ms, expected < 200ms");
  }

  @Test
  @DisplayName("TC-CUB-IDX-03: Enter and Leave events fire accurately during entity movement")
  @SuppressWarnings("unchecked")
  void testEnterAndLeaveEventTriggering() throws Exception {
    final var world = createMockWorld("world_movement");
    final var playerUUID = UUID.randomUUID();
    final var player = createMockPlayer(playerUUID, "TestPlayer", world);

    // Cuboid located at x: 10..20, y: 60..70, z: 10..20
    final var cuboid = new Cuboid(
      new Location(world, 10, 60, 10),
      new Location(world, 20, 70, 20)
    );
    this.service.register(cuboid);

    final var handleMovementMethod = CuboidServiceImpl.class.getDeclaredMethod(
      "handleMovement", Entity.class, Location.class, Location.class, Cancellable.class
    );
    handleMovementMethod.setAccessible(true);

    final var cancellable = new Cancellable() {
      private boolean cancelled = false;
      @Override public boolean isCancelled() { return this.cancelled; }
      @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    };

    // 1. Move from outside (0, 64, 0) to inside (15, 64, 15)
    final var locOutside = new Location(world, 0, 64, 0);
    final var locInside1 = new Location(world, 15, 64, 15);
    handleMovementMethod.invoke(this.service, player, locOutside, locInside1, cancellable);

    assertEquals(1, this.firedEvents.size());
    assertInstanceOf(CuboidPlayerEnterEvent.class, this.firedEvents.get(0));
    final var enterEvent = (CuboidPlayerEnterEvent) this.firedEvents.get(0);
    assertEquals(cuboid, enterEvent.getCuboid());
    assertEquals(player, enterEvent.getPlayer());
    assertTrue(this.service.getCuboidsOf(playerUUID).contains(cuboid));

    // 2. Move inside cuboid from (15, 64, 15) to (16, 64, 16) -> No enter or leave
    this.firedEvents.clear();
    final var locInside2 = new Location(world, 16, 64, 16);
    handleMovementMethod.invoke(this.service, player, locInside1, locInside2, cancellable);
    assertEquals(0, this.firedEvents.size());
    assertTrue(this.service.getCuboidsOf(playerUUID).contains(cuboid));

    // 3. Move from inside (16, 64, 16) to outside (50, 64, 50) -> Leave event
    this.firedEvents.clear();
    final var locOutside2 = new Location(world, 50, 64, 50);
    handleMovementMethod.invoke(this.service, player, locInside2, locOutside2, cancellable);

    assertEquals(1, this.firedEvents.size());
    assertInstanceOf(CuboidPlayerLeaveEvent.class, this.firedEvents.get(0));
    final var leaveEvent = (CuboidPlayerLeaveEvent) this.firedEvents.get(0);
    assertEquals(cuboid, leaveEvent.getCuboid());
    assertEquals(player, leaveEvent.getPlayer());
    assertFalse(this.service.getCuboidsOf(playerUUID).contains(cuboid));
  }

  @Test
  @DisplayName("TC-CUB-IDX-04: Event cancellation cancels movement and preserves tracking invariants")
  void testEventCancellation() throws Exception {
    final var world = createMockWorld("world_cancel");
    final var playerUUID = UUID.randomUUID();
    final var player = createMockPlayer(playerUUID, "CancelPlayer", world);

    final var cuboid = new Cuboid(new Location(world, 0, 60, 0), new Location(world, 10, 70, 10));
    this.service.register(cuboid);

    final var handleMovementMethod = CuboidServiceImpl.class.getDeclaredMethod(
      "handleMovement", Entity.class, Location.class, Location.class, Cancellable.class
    );
    handleMovementMethod.setAccessible(true);

    final var cancellable = new Cancellable() {
      private boolean cancelled = false;
      @Override public boolean isCancelled() { return this.cancelled; }
      @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    };

    // Enable auto-cancellation of fired events
    this.cancelFiredEvents = true;

    // Attempt to enter cuboid
    handleMovementMethod.invoke(
      this.service, player,
      new Location(world, -10, 64, -10),
      new Location(world, 5, 64, 5),
      cancellable
    );

    // Event must be cancelled and player must NOT be tracked inside cuboid
    assertTrue(cancellable.isCancelled(), "Underlying movement event must be cancelled");
    assertFalse(this.service.getCuboidsOf(playerUUID).contains(cuboid));
  }

  @Test
  @DisplayName("TC-CUB-IDX-05: PlayerQuitEvent and EntityRemoveEvent evict tracking state cleanly")
  @SuppressWarnings({"unchecked", "removal"})
  void testQuitAndRemoveCleanup() throws Exception {
    final var world = createMockWorld("world_cleanup");
    final var playerUUID = UUID.randomUUID();
    final var entityUUID = UUID.randomUUID();
    final var player = createMockPlayer(playerUUID, "QuittingPlayer", world);
    final var entity = createMockEntity(entityUUID, world);

    final var cuboid = new Cuboid(new Location(world, 0, 0, 0), new Location(world, 10, 10, 10));
    this.service.register(cuboid);

    final var playerCuboidsField = CuboidServiceImpl.class.getDeclaredField("playerCuboids");
    playerCuboidsField.setAccessible(true);
    final var playerCuboids = (Map<UUID, Set<Cuboid>>) playerCuboidsField.get(this.service);

    // Manually simulate tracked cuboids
    playerCuboids.computeIfAbsent(playerUUID, _ -> new HashSet<>()).add(cuboid);
    playerCuboids.computeIfAbsent(entityUUID, _ -> new HashSet<>()).add(cuboid);

    assertEquals(1, this.service.getCuboidsOf(playerUUID).size());
    assertEquals(1, this.service.getCuboidsOf(entityUUID).size());

    // 1. Trigger PlayerQuitEvent reflection
    final var onPlayerQuitMethod = CuboidServiceImpl.class.getDeclaredMethod("onPlayerQuit", PlayerQuitEvent.class);
    onPlayerQuitMethod.setAccessible(true);
    final var quitEvent = new PlayerQuitEvent(player, Component.empty());
    onPlayerQuitMethod.invoke(this.service, quitEvent);

    assertEquals(0, this.service.getCuboidsOf(playerUUID).size());
    assertFalse(playerCuboids.containsKey(playerUUID), "Player UUID must be scrubbed from playerCuboids");

    // 2. Trigger EntityRemoveEvent reflection
    final var onEntityRemoveMethod = CuboidServiceImpl.class.getDeclaredMethod("onEntityRemove", EntityRemoveEvent.class);
    onEntityRemoveMethod.setAccessible(true);
    final var removeEvent = new EntityRemoveEvent(entity, EntityRemoveEvent.Cause.DESPAWN);
    onEntityRemoveMethod.invoke(this.service, removeEvent);

    assertEquals(0, this.service.getCuboidsOf(entityUUID).size());
    assertFalse(playerCuboids.containsKey(entityUUID), "Entity UUID must be scrubbed from playerCuboids");
  }

  @Test
  @DisplayName("TC-CUB-IDX-06: onClose clears all cuboids, chunk indexes, and player tracking maps")
  @SuppressWarnings("unchecked")
  void testOnCloseClearsAllState() throws Exception {
    final var world = createMockWorld("world_close");
    final var cuboid = new Cuboid(new Location(world, 0, 0, 0), new Location(world, 16, 16, 16));
    this.service.register(cuboid);

    final var playerUUID = UUID.randomUUID();
    final var playerCuboidsField = CuboidServiceImpl.class.getDeclaredField("playerCuboids");
    playerCuboidsField.setAccessible(true);
    final var playerCuboids = (Map<UUID, Set<Cuboid>>) playerCuboidsField.get(this.service);
    playerCuboids.computeIfAbsent(playerUUID, _ -> new HashSet<>()).add(cuboid);

    assertFalse(this.service.getCuboids().isEmpty());

    this.service.onClose();

    assertTrue(this.service.getCuboids().isEmpty());
    assertTrue(this.service.getCuboidsOf(playerUUID).isEmpty());

    final var chunkIndexField = CuboidServiceImpl.class.getDeclaredField("chunkIndex");
    chunkIndexField.setAccessible(true);
    final var chunkIndex = (Map<UUID, Long2ObjectOpenHashMap<List<Cuboid>>>) chunkIndexField.get(this.service);
    assertTrue(chunkIndex.isEmpty(), "chunkIndex must be empty after onClose");
  }

  @Test
  @DisplayName("TC-CUB-CONCURRENCY-01: Concurrent registration, unregistration, and snapshot reads do not throw CME")
  void testConcurrentRegistrationAndIteration() throws Exception {
    final var world = createMockWorld("world_concurrent");
    final var executor = Executors.newFixedThreadPool(16);
    final var errors = new AtomicInteger();
    final var running = new AtomicBoolean(true);

    final var writerTasks = 8;
    for (var t = 0; t < writerTasks; t++) {
      final var threadId = t;
      executor.submit(() -> {
        try {
          while (running.get()) {
            final var cuboid = new Cuboid(
              new Location(world, threadId * 10, 0, threadId * 10),
              new Location(world, threadId * 10 + 5, 10, threadId * 10 + 5)
            );
            this.service.register(cuboid);
            this.service.unregister(cuboid);
          }
        } catch (Throwable e) {
          errors.incrementAndGet();
        }
      });
    }

    final var readerTasks = 8;
    for (var t = 0; t < readerTasks; t++) {
      executor.submit(() -> {
        try {
          while (running.get()) {
            for (final var c : this.service.getCuboids()) {
              assertNotNull(c);
            }
          }
        } catch (Throwable e) {
          errors.incrementAndGet();
        }
      });
    }

    Thread.sleep(250);
    running.set(false);
    executor.shutdown();
    assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS));
    assertEquals(0, errors.get(), "Zero exceptions must occur during concurrent read/write operations");
  }

  @Test
  @DisplayName("TC-CUB-BOUNDS-01: Large cuboid exceeding MAX_INDEXABLE_CHUNKS routes to fallback without hanging")
  @SuppressWarnings("unchecked")
  void testLargeCuboidBoundingGuard() throws Exception {
    final var world = createMockWorld("world_massive");
    // Spans 20,000 blocks (~1,250 x 1,250 chunks = 1,562,500 chunks, > 10,000)
    final var largeCuboid = new Cuboid(
      new Location(world, -10000, 0, -10000),
      new Location(world, 10000, 255, 10000)
    );

    final var start = System.currentTimeMillis();
    this.service.register(largeCuboid);
    final var durationMs = System.currentTimeMillis() - start;

    assertTrue(durationMs < 50, "Registration of massive cuboid must be instantaneous (<50ms), took " + durationMs + "ms");
    assertTrue(this.service.getCuboids().contains(largeCuboid));

    // Verify chunkIndex does NOT contain 1.5M entries
    final var chunkIndexField = CuboidServiceImpl.class.getDeclaredField("chunkIndex");
    chunkIndexField.setAccessible(true);
    final var chunkIndex = (Map<UUID, Long2ObjectOpenHashMap<List<Cuboid>>>) chunkIndexField.get(this.service);
    final var worldIndex = chunkIndex.get(world.getUID());
    assertTrue(worldIndex == null || worldIndex.isEmpty(), "World chunk index must not allocate chunks for massive cuboid");

    this.service.unregister(largeCuboid);
    assertFalse(this.service.getCuboids().contains(largeCuboid));
  }
}
