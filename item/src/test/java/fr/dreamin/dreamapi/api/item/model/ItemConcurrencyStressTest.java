package fr.dreamin.dreamapi.api.item.model;

import fr.dreamin.dreamapi.core.item.handler.CooldownHandler;
import fr.dreamin.dreamapi.core.item.service.ItemRegistryServiceImpl;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Item & Cooldown Concurrency Stress Tests (Milestone 2 Empirical Challenge)")
class ItemConcurrencyStressTest {

  private Player createMockPlayer(final UUID uuid, final String name) {
    return (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (_, method, _) -> switch (method.getName()) {
        case "getUniqueId" -> uuid;
        case "getName" -> name;
        case "sendMessage" -> null;
        case "setCooldown" -> null;
        default -> null;
      }
    );
  }

  private Plugin createMockPlugin() {
    return (Plugin) Proxy.newProxyInstance(
      Plugin.class.getClassLoader(),
      new Class<?>[]{Plugin.class},
      (_, method, _) -> switch (method.getName()) {
        case "getName" -> "MockPlugin";
        default -> null;
      }
    );
  }

  private ItemStack createMockItemStack() {
    return null;
  }

  private ItemDefinition createMockDefinition(final String id, final ItemStack item) {
    return new ItemDefinition(id, item, Collections.emptySet(), Collections.emptyMap());
  }

  @Test
  @DisplayName("CooldownHandler: 16 concurrent threads race on single player cooldown — exactly 1 succeeds")
  void testCooldownHandlerSinglePlayerConcurrentBurst() throws InterruptedException {
    final var cooldown = Duration.ofMillis(300);
    final var handler = new CooldownHandler(cooldown, Component.text("On Cooldown"));
    final var uuid = UUID.randomUUID();
    final var player = createMockPlayer(uuid, "SpeedRunner");
    final var item = createMockItemStack();
    final var ctx = new ItemContext(player, item, (Event) null);

    final var threadCount = 16;
    final var barrier = new CyclicBarrier(threadCount);
    final var latch = new CountDownLatch(threadCount);
    final var allowedCount = new AtomicInteger();
    final var blockedCount = new AtomicInteger();
    final var executor = Executors.newFixedThreadPool(threadCount);

    for (var i = 0; i < threadCount; i++) {
      executor.submit(() -> {
        try {
          barrier.await();
          final var blocked = handler.handle(ctx);
          if (blocked)
            blockedCount.incrementAndGet();
          else
            allowedCount.incrementAndGet();
        } catch (final Exception ignored) {
        } finally {
          latch.countDown();
        }
      });
    }

    assertTrue(latch.await(5, TimeUnit.SECONDS), "Concurrent burst must complete within 5s");
    executor.shutdown();

    assertEquals(1, allowedCount.get(), "Exactly 1 thread must be allowed through the cooldown");
    assertEquals(threadCount - 1, blockedCount.get(), "Remaining 15 threads must be blocked by cooldown");
  }

  @Test
  @DisplayName("CooldownHandler: Reset after expiration allows subsequent burst winner")
  void testCooldownHandlerExpiryAndReset() throws InterruptedException {
    final var cooldown = Duration.ofMillis(60);
    final var handler = new CooldownHandler(cooldown, Component.text("On Cooldown"));
    final var player = createMockPlayer(UUID.randomUUID(), "TimeTraveler");
    final var ctx = new ItemContext(player, createMockItemStack(), (Event) null);

    // Initial burst
    assertFalse(handler.handle(ctx), "First attempt must succeed");
    assertTrue(handler.handle(ctx), "Immediate second attempt must be blocked");

    // Wait past cooldown expiration
    Thread.sleep(90);

    // Burst after expiration
    assertFalse(handler.handle(ctx), "Attempt after cooldown expires must succeed");
    assertTrue(handler.handle(ctx), "Subsequent immediate attempt must be blocked again");
  }

  @Test
  @DisplayName("CooldownHandler: Multi-player concurrency across 20 threads maintains isolated per-player state")
  void testCooldownHandlerMultiPlayerConcurrency() throws InterruptedException {
    final var handler = new CooldownHandler(Duration.ofSeconds(10), Component.text("Cooldown"));
    final var playerCount = 10;
    final var players = new Player[playerCount];
    for (var i = 0; i < playerCount; i++)
      players[i] = createMockPlayer(UUID.randomUUID(), "Player_" + i);

    final var threadCount = 20;
    final var iterations = 100;
    final var executor = Executors.newFixedThreadPool(threadCount);
    final var latch = new CountDownLatch(threadCount);
    final var successesPerPlayer = new ConcurrentHashMap<UUID, AtomicInteger>();

    for (final var p : players)
      successesPerPlayer.put(p.getUniqueId(), new AtomicInteger());

    for (var t = 0; t < threadCount; t++) {
      final var threadIdx = t;
      executor.submit(() -> {
        try {
          for (var i = 0; i < iterations; i++) {
            final var targetPlayer = players[(threadIdx + i) % playerCount];
            final var ctx = new ItemContext(targetPlayer, createMockItemStack(), (Event) null);
            final var blocked = handler.handle(ctx);
            if (!blocked)
              successesPerPlayer.get(targetPlayer.getUniqueId()).incrementAndGet();
          }
        } finally {
          latch.countDown();
        }
      });
    }

    assertTrue(latch.await(10, TimeUnit.SECONDS), "Multiplayer concurrency must complete cleanly");
    executor.shutdown();

    for (final var p : players)
      assertEquals(1, successesPerPlayer.get(p.getUniqueId()).get(), "Each player should have exactly 1 success within the 10s cooldown window");
  }

  @Test
  @DisplayName("ItemRegistryServiceImpl: 16 threads concurrent registration, unregistration, and snapshot iteration")
  void testItemRegistryServiceImplConcurrentLifecycle() throws InterruptedException {
    final var service = new ItemRegistryServiceImpl(createMockPlugin());
    final var threadCount = 16;
    final var itemsPerThread = 100;
    final var executor = Executors.newFixedThreadPool(threadCount);
    final var latch = new CountDownLatch(threadCount);
    final var errors = new CopyOnWriteArrayList<Throwable>();

    for (var t = 0; t < threadCount; t++) {
      final var threadId = t;
      executor.submit(() -> {
        try {
          for (var i = 0; i < itemsPerThread; i++) {
            final var id = "thread_" + threadId + "_item_" + i;
            final var def = createMockDefinition(id, createMockItemStack());
            service.register(def);
            assertNotNull(service.get(id));

            // Snapshot read during registration
            final var all = service.getAllRegisteredItems();
            assertFalse(all.isEmpty());

            if (i % 2 == 0) {
              service.unregister(id);
              assertNull(service.get(id));
            }
          }
        } catch (final Throwable e) {
          errors.add(e);
        } finally {
          latch.countDown();
        }
      });
    }

    assertTrue(latch.await(10, TimeUnit.SECONDS), "Concurrent lifecycle test must finish within 10s");
    executor.shutdown();

    assertTrue(errors.isEmpty(), "Zero ConcurrentModificationException or concurrency errors expected: " + errors);
    assertEquals((threadCount * itemsPerThread) / 2, service.getAllRegisteredItems().size());
  }

  @Test
  @DisplayName("ItemRegistryServiceImpl: Concurrent putIfAbsent registration deduplication")
  void testItemRegistryDuplicateRegistrationRace() throws InterruptedException {
    final var service = new ItemRegistryServiceImpl(createMockPlugin());
    final var threadCount = 16;
    final var barrier = new CyclicBarrier(threadCount);
    final var latch = new CountDownLatch(threadCount);
    final var successCount = new AtomicInteger();
    final var duplicateExceptions = new AtomicInteger();
    final var executor = Executors.newFixedThreadPool(threadCount);

    for (var t = 0; t < threadCount; t++) {
      executor.submit(() -> {
        try {
          barrier.await();
          final var def = createMockDefinition("exclusive_item", createMockItemStack());
          service.register(def);
          successCount.incrementAndGet();
        } catch (final IllegalStateException e) {
          if (e.getMessage().contains("already registered"))
            duplicateExceptions.incrementAndGet();
        } catch (final Exception ignored) {
        } finally {
          latch.countDown();
        }
      });
    }

    assertTrue(latch.await(5, TimeUnit.SECONDS));
    executor.shutdown();

    assertEquals(1, successCount.get(), "Exactly one thread must succeed registering 'exclusive_item'");
    assertEquals(threadCount - 1, duplicateExceptions.get(), "All other 15 threads must receive IllegalStateException");
    assertNotNull(service.get("exclusive_item"));
  }
}
