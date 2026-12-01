package fr.dreamin.dreamapi.test.gui;

import fr.dreamin.dreamapi.api.gui.model.GuiInterface;
import fr.dreamin.dreamapi.core.gui.service.GuiServiceImpl;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import xyz.xenondevs.invui.gui.Gui;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("GuiServiceImpl Bounded History & Concurrency Tests")
class GuiServiceImplTest {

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
  void testHistoryBoundedAt20() {
    final var service = new GuiServiceImpl();
    final var uuid = UUID.randomUUID();
    final var player = createMockPlayer(uuid, "TestUser");

    for (var i = 1; i <= 35; i++)
      service.recordOpen(player, createDummyGui("Menu_" + i));

    final var history = service.getHistory(uuid);
    assertEquals(20, history.size(), "History must be bounded at MAX_HISTORY_SIZE (20)");
    assertEquals(Component.text("Menu_35"), history.get(0).getGui().name(player), "Most recent GUI must be at index 0");
    assertEquals(Component.text("Menu_16"), history.get(19).getGui().name(player), "Oldest retained GUI must be Menu_16 (FIFO eviction of 1..15)");
  }

  @Test
  void testClearRemovesSessionAndHistory() {
    final var service = new GuiServiceImpl();
    final var uuid = UUID.randomUUID();
    final var player = createMockPlayer(uuid, "TestUser");

    service.recordOpen(player, createDummyGui("Main"));
    assertNotNull(service.getCurrentSession(uuid));
    assertFalse(service.getHistory(uuid).isEmpty());

    service.clear(uuid);
    assertNull(service.getCurrentSession(uuid));
    assertTrue(service.getHistory(uuid).isEmpty());
  }

  @Test
  void testConcurrentAccessDoesNotThrow() throws Exception {
    final var service = new GuiServiceImpl();
    final var uuid = UUID.randomUUID();
    final var player = createMockPlayer(uuid, "ConcurrentUser");
    final var threadCount = 8;
    final var totalTasks = 100;
    final var executor = Executors.newFixedThreadPool(threadCount);
    final var latch = new CountDownLatch(totalTasks);

    for (var i = 0; i < totalTasks; i++) {
      final var idx = i;
      executor.submit(() -> {
        try {
          if (idx % 2 == 0)
            service.recordOpen(player, createDummyGui("GUI_" + idx));
          else {
            service.getHistory(uuid);
            service.getPreviousGui(uuid);
          }
        } finally {
          latch.countDown();
        }
      });
    }

    assertTrue(latch.await(5, TimeUnit.SECONDS));
    executor.shutdown();
    assertTrue(service.getHistory(uuid).size() <= 20);
  }
}
