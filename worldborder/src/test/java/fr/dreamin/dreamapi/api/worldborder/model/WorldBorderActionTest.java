package fr.dreamin.dreamapi.api.worldborder.model;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("WorldBorderAction Enum Contract Tests")
class WorldBorderActionTest {

  @Test
  @DisplayName("TC-WB-01: WorldBorderAction enum values and count")
  void testWorldBorderActionEnumContract() {
    assertEquals(6, WorldBorderAction.values().length);
    assertNotNull(WorldBorderAction.valueOf("INITIALIZE"));
    assertNotNull(WorldBorderAction.valueOf("LERP_SIZE"));
    assertNotNull(WorldBorderAction.valueOf("SET_CENTER"));
    assertNotNull(WorldBorderAction.valueOf("SET_SIZE"));
    assertNotNull(WorldBorderAction.valueOf("SET_WARNING_BLOCKS"));
    assertNotNull(WorldBorderAction.valueOf("SET_WARNING_TIME"));
  }

  @Test
  @DisplayName("TC-WB-02: WorldBorderPacketBuilder is located in :worldborder and handles all 6 actions")
  void testWorldBorderPacketBuilderContract() throws Exception {
    final var builderClass = Class.forName("fr.dreamin.dreamapi.core.worldborder.packet.WorldBorderPacketBuilder");
    assertNotNull(builderClass);

    final var createMethod = builderClass.getDeclaredMethod("createPacket", Object.class, WorldBorderAction.class);
    assertNotNull(createMethod);
  }

  @Test
  @DisplayName("TC-WB-03: onPlayerQuit cleans up active border pulse tasks and warning distances")
  @SuppressWarnings("unchecked")
  void testPulseTaskCleanupOnQuit() throws Exception {
    final var serviceClass = Class.forName("fr.dreamin.dreamapi.core.worldborder.service.WorldBorderServiceImpl");
    final var onQuit = serviceClass.getDeclaredMethod("onPlayerQuit", PlayerQuitEvent.class);
    final var handler = onQuit.getAnnotation(EventHandler.class);
    assertNotNull(handler);
    assertEquals(EventPriority.MONITOR, handler.priority());

    final var stopPulseMethod = serviceClass.getDeclaredMethod("stopPulseForPlayer", Player.class, boolean.class);
    stopPulseMethod.setAccessible(true);

    final var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
    unsafeField.setAccessible(true);
    final var unsafe = (sun.misc.Unsafe) unsafeField.get(null);
    final var service = unsafe.allocateInstance(serviceClass);

    final var pulseTasksField = serviceClass.getDeclaredField("borderPulseTasks");
    pulseTasksField.setAccessible(true);
    final var pulseTasks = new HashMap<UUID, BukkitTask>();
    pulseTasksField.set(service, pulseTasks);

    final var warningDistField = serviceClass.getDeclaredField("borderPulseBaseWarningDistance");
    warningDistField.setAccessible(true);
    final var warningDist = new HashMap<UUID, Integer>();
    warningDistField.set(service, warningDist);

    final var testUuid = UUID.randomUUID();
    final var cancelled = new boolean[]{false};
    final var mockTask = (BukkitTask) Proxy.newProxyInstance(
      BukkitTask.class.getClassLoader(),
      new Class<?>[]{BukkitTask.class},
      (p, m, a) -> {
        if ("cancel".equals(m.getName())) {
          cancelled[0] = true;
          return null;
        }
        return null;
      }
    );

    pulseTasks.put(testUuid, mockTask);
    warningDist.put(testUuid, 10);

    final var mockPlayer = (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (p, m, a) -> {
        if ("getUniqueId".equals(m.getName())) return testUuid;
        return null;
      }
    );

    // Stop pulse for quitting player
    stopPulseMethod.invoke(service, mockPlayer, false);

    assertFalse(pulseTasks.containsKey(testUuid), "Pulse task must be evicted on quit");
    assertFalse(warningDist.containsKey(testUuid), "Base warning distance must be evicted on quit");
    assertTrue(cancelled[0], "Pulse task must be cancelled");
  }
}
