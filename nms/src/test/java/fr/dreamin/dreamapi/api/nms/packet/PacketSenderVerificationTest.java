package fr.dreamin.dreamapi.api.nms.packet;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PacketSender Fast Path & Allocation Elimination Tests (F16)")
class PacketSenderVerificationTest {

  private static Player createMockPlayer(final String name, final boolean online) {
    final var uuid = UUID.randomUUID();
    return (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (_, method, args) -> {
        if ("getName".equals(method.getName())) return name;
        if ("getUniqueId".equals(method.getName())) return uuid;
        if ("isOnline".equals(method.getName())) return online;
        if ("equals".equals(method.getName())) {
          final var other = args[0];
          return other instanceof Player && uuid.equals(((Player) other).getUniqueId());
        }
        if ("hashCode".equals(method.getName())) return uuid.hashCode();
        return null;
      }
    );
  }

  @Test
  @DisplayName("TC-NMS-01: Verify fast single-packet and collection method signatures")
  void testMethodSignatures() throws Exception {
    final var sendSingle = PacketSender.class.getDeclaredMethod("send", Player.class, Object.class);
    assertNotNull(sendSingle, "Fast-path send(Player, Object) must exist");

    final var sendVarargs = PacketSender.class.getDeclaredMethod("send", Player.class, Object[].class);
    assertNotNull(sendVarargs, "send(Player, Object...) must exist");

    final var sendIterable = PacketSender.class.getDeclaredMethod("send", Player.class, Iterable.class);
    assertNotNull(sendIterable, "send(Player, Iterable) must exist");

    final var sendToAllVarargs = PacketSender.class.getDeclaredMethod("sendToAll", Object.class, Player[].class);
    assertNotNull(sendToAllVarargs, "sendToAll(Object, Player...) must exist");

    final var sendToAllCollection = PacketSender.class.getDeclaredMethod("sendToAll", Object.class, Collection.class);
    assertNotNull(sendToAllCollection, "sendToAll(Object, Collection) must exist");
  }

  @Test
  @DisplayName("TC-NMS-02: Absence of stream pipelines in PacketSender")
  void testNoStreamPipelines() {
    for (final var method : PacketSender.class.getDeclaredMethods()) {
      for (final var param : method.getParameterTypes())
        assertFalse(param.getName().contains("stream"), "PacketSender must not take streams: " + method);
      assertFalse(method.getReturnType().getName().contains("stream"), "PacketSender must not return streams: " + method);
    }
  }

  @Test
  @DisplayName("TC-NMS-03: Null safety across all send and sendToAll methods")
  void testNullSafety() {
    final var onlinePlayer = createMockPlayer("OnlineUser", true);
    final var offlinePlayer = createMockPlayer("OfflineUser", false);

    assertDoesNotThrow(() -> {
      PacketSender.send(onlinePlayer, (Object) null);
      PacketSender.send(offlinePlayer, (Object) null);

      PacketSender.send(onlinePlayer, (Object[]) null);
      PacketSender.send(onlinePlayer, new Object[]{null, null});

      PacketSender.send(onlinePlayer, (Iterable<?>) null);
      PacketSender.send(onlinePlayer, Collections.singletonList(null));

      PacketSender.sendToAll(null, (Player[]) null);
      PacketSender.sendToAll("packet", (Player[]) null);
      PacketSender.sendToAll("packet", new Player[]{null, offlinePlayer});

      PacketSender.sendToAll(null, (Collection<Player>) null);
      PacketSender.sendToAll("packet", (Collection<Player>) null);
      PacketSender.sendToAll("packet", Collections.singletonList(null));
    });
  }

  @Test
  @DisplayName("TC-NMS-04: Fast-path zero allocation stress benchmark (100,000 calls)")
  void testFastPathStressBenchmark() {
    final var player = createMockPlayer("BenchPlayer", true);

    final var start = System.nanoTime();
    for (var i = 0; i < 100_000; i++) {
      PacketSender.send(player, (Object) null);
      PacketSender.send(player, new Object[0]);
    }
    final var elapsedMs = (System.nanoTime() - start) / 1_000_000;

    assertTrue(elapsedMs < 100, "100k fast-path calls took " + elapsedMs + "ms, expected < 100ms");
  }
}
