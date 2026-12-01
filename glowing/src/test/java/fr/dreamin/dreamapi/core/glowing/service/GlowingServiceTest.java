package fr.dreamin.dreamapi.core.glowing.service;

import fr.dreamin.dreamapi.api.glowing.entity.GlowingEntityManager;
import fr.dreamin.dreamapi.api.glowing.service.GlowingService;
import fr.dreamin.dreamapi.api.glowing.team.TeamDataCache;
import fr.dreamin.dreamapi.api.glowing.team.TeamOptions;
import fr.dreamin.dreamapi.api.services.DreamService;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.Team;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("GlowingService & Lifecycle Tests")
class GlowingServiceTest {

  @Test
  @DisplayName("TC-GLOW-01: GlowingServiceImpl implements expected contracts and initializes cleanly")
  void testServiceContractsAndInitialization() {
    final var service = new GlowingServiceImpl(null);

    assertInstanceOf(GlowingService.class, service);
    assertInstanceOf(DreamService.class, service);
    assertInstanceOf(Listener.class, service);

    assertNotNull(service.getEntityManager());
    assertNotNull(service.getGlowingBlocks());
    assertNotNull(service.getEntityAnimations());
    assertNotNull(service.getBlockAnimations());

    final var stats = service.getStats();
    assertNotNull(stats);
    assertEquals(0, stats.getActiveViewers());
    assertEquals(0, stats.getTotalGlowingEntities());
    assertEquals(0, stats.getTotalGlowingBlocks());
    assertEquals(0, stats.getTotalOperations());
    assertTrue(stats.getColorDistribution().isEmpty());
    assertTrue(stats.getViewerEntityCounts().isEmpty());
    assertTrue(stats.getViewerBlockCounts().isEmpty());
  }

  @Test
  @DisplayName("TC-GLOW-02: GlowingServiceImpl onClose cleanly shuts down and resets state")
  void testOnCloseCleansUpState() {
    final var service = new GlowingServiceImpl(null);
    assertDoesNotThrow(service::onClose);

    final var stats = service.getStats();
    assertEquals(0, stats.getActiveViewers());
    assertEquals(0, stats.getTotalGlowingEntities());
    assertEquals(0, stats.getTotalGlowingBlocks());
  }

  @Test
  @DisplayName("TC-GLOW-03: TeamOptions factory presets produce valid configurations")
  void testTeamOptionsPresets() {
    final var noCollision = TeamOptions.noCollision();
    assertEquals(Team.OptionStatus.NEVER, noCollision.getCollisionRule());

    final var hideTag = TeamOptions.hideNameTag();
    assertEquals(Team.OptionStatus.NEVER, hideTag.getNameTagVisibility());

    final var ghost = TeamOptions.ghostMode();
    assertEquals(Team.OptionStatus.NEVER, ghost.getCollisionRule());
    assertEquals(Team.OptionStatus.NEVER, ghost.getNameTagVisibility());
  }

  @Test
  @DisplayName("TC-GLOW-04: TeamDataCache creates and clears cache without server")
  void testTeamDataCacheLifecycle() {
    final var cache = new TeamDataCache(999);
    assertNotNull(cache);
    assertDoesNotThrow(cache::clear);
  }

  @Test
  @DisplayName("TC-GLOW-05: GlowingEntityManager tracks UID and shuts down cleanly")
  void testGlowingEntityManagerLifecycle() {
    final var manager = new GlowingEntityManager(777);
    assertEquals(777, manager.getUid());
    assertNotNull(manager.getTeamCache());
    assertTrue(manager.getPlayerDataMap().isEmpty());
    assertDoesNotThrow(manager::shutdown);
  }

  @Test
  @DisplayName("TC-GLOW-06: ViewerState uses UUID and BlockKey instead of strong Entity and Block references")
  void testViewerStateTypesAvoidStrongReferences() throws Exception {
    final var viewerStateClass = Class.forName("fr.dreamin.dreamapi.core.glowing.service.GlowingServiceImpl$ViewerState");

    final var entitiesField = viewerStateClass.getDeclaredField("entities");
    final var entitiesType = (ParameterizedType) entitiesField.getGenericType();
    final var entityKeyType = entitiesType.getActualTypeArguments()[0];
    assertEquals(UUID.class, entityKeyType, "ViewerState.entities key MUST be UUID, not Entity");

    final var blocksField = viewerStateClass.getDeclaredField("blocks");
    final var blocksType = (ParameterizedType) blocksField.getGenericType();
    final var blockKeyType = blocksType.getActualTypeArguments()[0];
    assertNotEquals("org.bukkit.block.Block", blockKeyType.getTypeName(), "ViewerState.blocks key must NOT be Block");
    assertTrue(blockKeyType.getTypeName().contains("BlockKey"), "ViewerState.blocks key must be BlockKey");
  }

  @Test
  @DisplayName("TC-GLOW-07: Listener annotations are present on quit, entity remove, and world change")
  void testEventListenerAnnotations() throws Exception {
    final var onQuit = GlowingServiceImpl.class.getDeclaredMethod("onPlayerQuit", PlayerQuitEvent.class);
    final var quitHandler = onQuit.getAnnotation(EventHandler.class);
    assertNotNull(quitHandler);
    assertEquals(EventPriority.MONITOR, quitHandler.priority());

    final var onEntityRemove = GlowingServiceImpl.class.getDeclaredMethod("onEntityRemove", EntityRemoveEvent.class);
    final var removeHandler = onEntityRemove.getAnnotation(EventHandler.class);
    assertNotNull(removeHandler);
    assertEquals(EventPriority.MONITOR, removeHandler.priority());
    assertTrue(removeHandler.ignoreCancelled());

    final var onWorldChange = GlowingServiceImpl.class.getDeclaredMethod("onPlayerChangedWorld", PlayerChangedWorldEvent.class);
    final var worldHandler = onWorldChange.getAnnotation(EventHandler.class);
    assertNotNull(worldHandler);
    assertEquals(EventPriority.MONITOR, worldHandler.priority());
  }

  @Test
  @DisplayName("TC-GLOW-08: cleanupViewer prunes viewer state and reverse indices cleanly")
  @SuppressWarnings("unchecked")
  void testCleanupViewerStateEviction() throws Exception {
    final var service = new GlowingServiceImpl(null);
    final var cleanupViewer = GlowingServiceImpl.class.getDeclaredMethod("cleanupViewer", Player.class);
    cleanupViewer.setAccessible(true);

    final var byViewerField = GlowingServiceImpl.class.getDeclaredField("byViewer");
    byViewerField.setAccessible(true);
    final var byViewer = (Map<UUID, Object>) byViewerField.get(service);

    final var viewersByEntityField = GlowingServiceImpl.class.getDeclaredField("viewersByEntity");
    viewersByEntityField.setAccessible(true);
    final var viewersByEntity = (Map<UUID, Set<UUID>>) viewersByEntityField.get(service);

    final var viewerId = UUID.randomUUID();
    final var entityId = UUID.randomUUID();

    // Populate state
    final var viewerStateClass = Class.forName("fr.dreamin.dreamapi.core.glowing.service.GlowingServiceImpl$ViewerState");
    final var stateConstructor = viewerStateClass.getDeclaredConstructor();
    stateConstructor.setAccessible(true);
    final var state = stateConstructor.newInstance();

    byViewer.put(viewerId, state);

    final var entityViewers = ConcurrentHashMap.<UUID>newKeySet();
    entityViewers.add(viewerId);
    viewersByEntity.put(entityId, entityViewers);

    assertFalse(byViewer.isEmpty());
    assertFalse(viewersByEntity.isEmpty());

    final var mockPlayer = (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (p, m, a) -> {
        if ("getUniqueId".equals(m.getName())) return viewerId;
        if ("getName".equals(m.getName())) return "TestViewer";
        return null;
      }
    );

    cleanupViewer.invoke(service, mockPlayer);

    assertFalse(byViewer.containsKey(viewerId), "byViewer must remove viewerId on quit");
    assertFalse(viewersByEntity.containsKey(entityId), "empty viewer set must be pruned from reverse index");
  }
}
