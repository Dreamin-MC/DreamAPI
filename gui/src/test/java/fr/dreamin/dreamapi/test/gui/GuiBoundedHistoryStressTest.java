package fr.dreamin.dreamapi.test.gui;

import fr.dreamin.dreamapi.api.gui.model.GuiInterface;
import fr.dreamin.dreamapi.core.gui.service.GuiServiceImpl;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import xyz.xenondevs.invui.gui.Gui;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("GuiServiceImpl Bounded History & Quit Cleanup Empirical Stress Tests")
class GuiBoundedHistoryStressTest {

  private Player createMockPlayer(final UUID uuid, final String name) {
    return (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (_, method, _) -> switch (method.getName()) {
        case "getUniqueId" -> uuid;
        case "getName" -> name;
        default -> null;
      }
    );
  }

  private GuiInterface createDummyGui(final String title) {
    return new GuiInterface() {
      @Override
      public Component name(final Player player) {
        return Component.text(title);
      }

      @Override
      public Gui guiUpper(final Player player) {
        return null;
      }
    };
  }

  @Test
  @DisplayName("Bounded history test: push 50 sessions and verify size never exceeds 20 with FIFO eviction")
  void testPush50SessionsBoundedAt20() {
    final var service = new GuiServiceImpl();
    final var uuid = UUID.randomUUID();
    final var player = createMockPlayer(uuid, "TestUser");

    for (var i = 1; i <= 50; i++) {
      service.recordOpen(player, createDummyGui("Menu_" + i));
      final var currentHistory = service.getHistory(uuid);
      assertTrue(currentHistory.size() <= 20, "History size must never exceed 20 at any point (was " + currentHistory.size() + " at step " + i + ")");
    }

    final var finalHistory = service.getHistory(uuid);
    assertEquals(20, finalHistory.size(), "Final history size must be exactly 20");

    // Most recent is Menu_50 at index 0
    assertEquals(Component.text("Menu_50"), finalHistory.get(0).getGui().name(player));
    // Oldest retained is Menu_31 at index 19 (1..30 were evicted in FIFO order)
    assertEquals(Component.text("Menu_31"), finalHistory.get(19).getGui().name(player));
  }

  @Test
  @DisplayName("Multi-threaded stress: 16 threads pushing 50 sessions concurrently across 10 players")
  void testConcurrentMultiPlayerBoundedHistory() throws InterruptedException {
    final var service = new GuiServiceImpl();
    final var playerCount = 10;
    final var players = new Player[playerCount];
    for (var i = 0; i < playerCount; i++)
      players[i] = createMockPlayer(UUID.randomUUID(), "Player_" + i);

    final var threadCount = 16;
    final var sessionsPerPush = 50;
    final var executor = Executors.newFixedThreadPool(threadCount);
    final var latch = new CountDownLatch(threadCount);
    final var errors = new CopyOnWriteArrayList<Throwable>();

    for (var t = 0; t < threadCount; t++) {
      final var threadIdx = t;
      executor.submit(() -> {
        try {
          for (var i = 1; i <= sessionsPerPush; i++) {
            final var player = players[(threadIdx + i) % playerCount];
            service.recordOpen(player, createDummyGui("Thread_" + threadIdx + "_Menu_" + i));

            final var history = service.getHistory(player.getUniqueId());
            if (history.size() > 20)
              errors.add(new AssertionError("History exceeded 20: " + history.size()));

            if (i % 5 == 0)
              service.getPreviousGui(player.getUniqueId());
          }
        } catch (final Throwable e) {
          errors.add(e);
        } finally {
          latch.countDown();
        }
      });
    }

    assertTrue(latch.await(10, TimeUnit.SECONDS), "Concurrent test must complete within 10s");
    executor.shutdown();

    assertTrue(errors.isEmpty(), "Zero concurrency errors expected: " + errors);
    for (final var p : players) {
      final var history = service.getHistory(p.getUniqueId());
      assertTrue(history.size() <= 20, "Player history must be bounded at <= 20");
    }
  }

  @Test
  @DisplayName("Player quit cleanup: onPlayerQuit purges both current session and history")
  void testPlayerQuitCleanup() {
    final var service = new GuiServiceImpl();
    final var uuid = UUID.randomUUID();
    final var player = createMockPlayer(uuid, "DisconnectingUser");

    for (var i = 1; i <= 25; i++)
      service.recordOpen(player, createDummyGui("Menu_" + i));

    assertNotNull(service.getCurrentSession(uuid));
    assertEquals(20, service.getHistory(uuid).size());

    final var quitEvent = new PlayerQuitEvent(player, Component.text("quit"));

    service.onPlayerQuit(quitEvent);

    assertNull(service.getCurrentSession(uuid), "Current session must be cleared upon quit");
    assertTrue(service.getHistory(uuid).isEmpty(), "History must be cleared upon quit");
  }
}
