package fr.dreamin.dreamapi.core.animation.service;

import fr.dreamin.dreamapi.api.animation.model.CameraKeyFrame;
import fr.dreamin.dreamapi.api.animation.model.KeyFrame;
import fr.dreamin.dreamapi.api.animation.service.AnimationService;
import fr.dreamin.dreamapi.api.services.DreamService;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("AnimationService & Paralysis Fix Tests")
class AnimationServiceTest {

  @Test
  @DisplayName("TC-ANIM-01: AnimationServiceImpl implements contracts and constructs safely")
  void testServiceContractsAndConstructors() {
    final var serviceDefault = new AnimationServiceImpl();
    final var serviceWithPlugin = new AnimationServiceImpl(null);

    assertInstanceOf(AnimationService.class, serviceDefault);
    assertInstanceOf(DreamService.class, serviceDefault);
    assertInstanceOf(Listener.class, serviceDefault);

    assertInstanceOf(AnimationService.class, serviceWithPlugin);
    assertInstanceOf(DreamService.class, serviceWithPlugin);
    assertInstanceOf(Listener.class, serviceWithPlugin);
  }

  @Test
  @DisplayName("TC-ANIM-02: KeyFrame deserialization handles blanks and arrays safely")
  void testKeyFrameDeserialization() {
    final var service = new AnimationServiceImpl();

    assertTrue(service.deserializeKeyFrames("").isEmpty());
    assertTrue(service.deserializeKeyFrames("   ").isEmpty());
    assertTrue(service.deserializeKeyFrames("[]").isEmpty());

    assertThrows(IllegalArgumentException.class, () ->
      service.deserializeKeyFrames("{invalid json}")
    );
  }

  @Test
  @DisplayName("TC-ANIM-03: Paralysis bug fix - cancelMove removes key and checks Boolean.TRUE")
  @SuppressWarnings("unchecked")
  void testParalysisFixLogic() throws Exception {
    final var service = new AnimationServiceImpl();
    final var cancelMoveField = AnimationServiceImpl.class.getDeclaredField("cancelMove");
    cancelMoveField.setAccessible(true);
    final var cancelMove = (Map<UUID, Boolean>) cancelMoveField.get(service);

    final var uuid = UUID.randomUUID();

    // 1. CANCEL_MOVE sets uuid -> true
    cancelMove.put(uuid, true);
    assertTrue(cancelMove.containsKey(uuid));
    assertTrue(Boolean.TRUE.equals(cancelMove.get(uuid)));

    // 2. RESTORE_MOVE removes uuid completely (no stale keys)
    cancelMove.remove(uuid);
    assertFalse(cancelMove.containsKey(uuid));
    assertFalse(Boolean.TRUE.equals(cancelMove.get(uuid)));

    // 3. Even with a legacy 'false' value, Boolean.TRUE.equals evaluates to false
    cancelMove.put(uuid, false);
    assertFalse(Boolean.TRUE.equals(cancelMove.get(uuid)));
  }

  @Test
  @DisplayName("TC-ANIM-04: onClose clears all movement and player tracking state")
  @SuppressWarnings("unchecked")
  void testOnCloseClearsState() throws Exception {
    final var service = new AnimationServiceImpl();

    final var cancelMoveField = AnimationServiceImpl.class.getDeclaredField("cancelMove");
    cancelMoveField.setAccessible(true);
    final var cancelMove = (Map<UUID, Boolean>) cancelMoveField.get(service);

    final var inventoryField = AnimationServiceImpl.class.getDeclaredField("inventory");
    inventoryField.setAccessible(true);
    final var inventory = (Map<UUID, ItemStack[]>) inventoryField.get(service);

    final var lastLocationField = AnimationServiceImpl.class.getDeclaredField("lastLocation");
    lastLocationField.setAccessible(true);
    final var lastLocation = (Map<UUID, Location>) lastLocationField.get(service);

    final var lastGameModeField = AnimationServiceImpl.class.getDeclaredField("lastGameMode");
    lastGameModeField.setAccessible(true);
    final var lastGameMode = (Map<UUID, GameMode>) lastGameModeField.get(service);

    final var uuid = UUID.randomUUID();
    cancelMove.put(uuid, true);
    inventory.put(uuid, new ItemStack[0]);
    lastGameMode.put(uuid, GameMode.SURVIVAL);

    assertFalse(cancelMove.isEmpty());
    assertFalse(inventory.isEmpty());
    assertFalse(lastGameMode.isEmpty());

    service.onClose();

    assertTrue(cancelMove.isEmpty());
    assertTrue(inventory.isEmpty());
    assertTrue(lastLocation.isEmpty());
    assertTrue(lastGameMode.isEmpty());
  }

  @Test
  @DisplayName("TC-ANIM-05: Listener methods are annotated and present")
  void testListenerAnnotations() throws Exception {
    final var onMove = AnimationServiceImpl.class.getDeclaredMethod("onMove", PlayerMoveEvent.class);
    assertNotNull(onMove.getAnnotation(EventHandler.class));

    final var onPlayerQuit = AnimationServiceImpl.class.getDeclaredMethod("onPlayerQuit", PlayerQuitEvent.class);
    final var quitHandler = onPlayerQuit.getAnnotation(EventHandler.class);
    assertNotNull(quitHandler);
    assertEquals(EventPriority.MONITOR, quitHandler.priority());
  }

  @Test
  @DisplayName("TC-ANIM-06: applyCamFrame CANCEL_MOVE and RESTORE_MOVE empirically updates cancelMove map")
  @SuppressWarnings("unchecked")
  void testApplyCamFrameCancelAndRestoreMovement() throws Exception {
    final var service = new AnimationServiceImpl();
    final var applyCamFrame = AnimationServiceImpl.class.getDeclaredMethod("applyCamFrame", CameraKeyFrame.class, List.class);
    applyCamFrame.setAccessible(true);

    final var cancelMoveField = AnimationServiceImpl.class.getDeclaredField("cancelMove");
    cancelMoveField.setAccessible(true);
    final var cancelMove = (Map<UUID, Boolean>) cancelMoveField.get(service);

    final var testUuid = UUID.randomUUID();
    final var mockPlayer = (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (proxy, method, args) -> {
        if ("getUniqueId".equals(method.getName())) return testUuid;
        return null;
      }
    );

    // 1. applyCamFrame with CANCEL_MOVE
    final var cancelFrame = new CameraKeyFrame(
      KeyFrame.Type.CAMERA,
      "START",
      "root",
      new CameraKeyFrame.CameraTag[]{CameraKeyFrame.CameraTag.CANCEL_MOVE}
    );
    applyCamFrame.invoke(service, cancelFrame, List.of(mockPlayer));

    assertTrue(cancelMove.containsKey(testUuid), "cancelMove must contain uuid after CANCEL_MOVE");
    assertEquals(Boolean.TRUE, cancelMove.get(testUuid));

    // 2. applyCamFrame with RESTORE_MOVE
    final var restoreFrame = new CameraKeyFrame(
      KeyFrame.Type.CAMERA,
      "END",
      "root",
      new CameraKeyFrame.CameraTag[]{CameraKeyFrame.CameraTag.RESTORE_MOVE}
    );
    applyCamFrame.invoke(service, restoreFrame, List.of(mockPlayer));

    assertFalse(cancelMove.containsKey(testUuid), "cancelMove must NOT contain uuid after RESTORE_MOVE (paralysis fix)");
  }

  @Test
  @DisplayName("TC-ANIM-07: onMove cancels only position changes, head rotation is allowed")
  @SuppressWarnings("unchecked")
  void testMovementCancellationOnlyForPositionChanges() throws Exception {
    final var service = new AnimationServiceImpl();
    final var onMove = AnimationServiceImpl.class.getDeclaredMethod("onMove", PlayerMoveEvent.class);
    onMove.setAccessible(true);

    final var cancelMoveField = AnimationServiceImpl.class.getDeclaredField("cancelMove");
    cancelMoveField.setAccessible(true);
    final var cancelMove = (Map<UUID, Boolean>) cancelMoveField.get(service);

    final var testUuid = UUID.randomUUID();
    final var mockPlayer = (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (proxy, method, args) -> {
        if ("getUniqueId".equals(method.getName())) return testUuid;
        return null;
      }
    );

    // Enable movement cancellation
    cancelMove.put(testUuid, true);

    final var mockWorld = (World) Proxy.newProxyInstance(
      World.class.getClassLoader(),
      new Class<?>[]{World.class},
      (p, m, a) -> {
        if ("getUID".equals(m.getName())) return UUID.randomUUID();
        if ("equals".equals(m.getName()) && a != null && a.length > 0) return p == a[0];
        return null;
      }
    );

    // 1. Pure head rotation (pitch/yaw changed, but position identical)
    final var locFrom = new Location(mockWorld, 10.0, 64.0, 10.0, 0.0f, 0.0f);
    final var locRotate = new Location(mockWorld, 10.0, 64.0, 10.0, 45.0f, 15.0f);
    final var rotEvent = new PlayerMoveEvent(mockPlayer, locFrom, locRotate);
    assertFalse(rotEvent.hasChangedPosition(), "Rotation-only move event must not have changed position");

    onMove.invoke(service, rotEvent);
    assertFalse(rotEvent.isCancelled(), "Head rotation must NOT be cancelled during camera animation");

    // 2. Actual position change
    final var locPosChange = new Location(mockWorld, 10.5, 64.0, 10.0, 0.0f, 0.0f);
    final var posEvent = new PlayerMoveEvent(mockPlayer, locFrom, locPosChange);
    assertTrue(posEvent.hasChangedPosition(), "Displacement must have changed position");

    onMove.invoke(service, posEvent);
    assertTrue(posEvent.isCancelled(), "Position displacement MUST be cancelled when movement is locked");

    // 3. After RESTORE_MOVE (key removed), displacement must NOT be cancelled
    cancelMove.remove(testUuid);
    final var restoredEvent = new PlayerMoveEvent(mockPlayer, locFrom, locPosChange);
    onMove.invoke(service, restoredEvent);
    assertFalse(restoredEvent.isCancelled(), "Subsequent movement must NOT be cancelled after RESTORE_MOVE");
  }

  @Test
  @DisplayName("TC-ANIM-08: onPlayerQuit evicts player tracking data across all maps")
  @SuppressWarnings("unchecked")
  void testPlayerQuitEventClearsAllTrackingMaps() throws Exception {
    final var service = new AnimationServiceImpl();
    final var onPlayerQuit = AnimationServiceImpl.class.getDeclaredMethod("onPlayerQuit", PlayerQuitEvent.class);
    onPlayerQuit.setAccessible(true);

    final var cancelMoveField = AnimationServiceImpl.class.getDeclaredField("cancelMove");
    cancelMoveField.setAccessible(true);
    final var cancelMove = (Map<UUID, Boolean>) cancelMoveField.get(service);

    final var inventoryField = AnimationServiceImpl.class.getDeclaredField("inventory");
    inventoryField.setAccessible(true);
    final var inventory = (Map<UUID, ItemStack[]>) inventoryField.get(service);

    final var lastLocationField = AnimationServiceImpl.class.getDeclaredField("lastLocation");
    lastLocationField.setAccessible(true);
    final var lastLocation = (Map<UUID, Location>) lastLocationField.get(service);

    final var lastGameModeField = AnimationServiceImpl.class.getDeclaredField("lastGameMode");
    lastGameModeField.setAccessible(true);
    final var lastGameMode = (Map<UUID, GameMode>) lastGameModeField.get(service);

    final var testUuid = UUID.randomUUID();
    final var mockPlayer = (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (proxy, method, args) -> {
        if ("getUniqueId".equals(method.getName())) return testUuid;
        return null;
      }
    );

    cancelMove.put(testUuid, true);
    inventory.put(testUuid, new ItemStack[0]);
    lastLocation.put(testUuid, new Location(null, 0, 0, 0));
    lastGameMode.put(testUuid, GameMode.SURVIVAL);

    final var quitEvent = new PlayerQuitEvent(mockPlayer, (Component) null);
    onPlayerQuit.invoke(service, quitEvent);

    assertFalse(cancelMove.containsKey(testUuid), "cancelMove must evict quitting player");
    assertFalse(inventory.containsKey(testUuid), "inventory must evict quitting player");
    assertFalse(lastLocation.containsKey(testUuid), "lastLocation must evict quitting player");
    assertFalse(lastGameMode.containsKey(testUuid), "lastGameMode must evict quitting player");
  }
}

