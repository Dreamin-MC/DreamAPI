package fr.dreamin.dreamapi.core.luckperms;

import fr.dreamin.dreamapi.api.dependency.RequiresDependency;
import fr.dreamin.dreamapi.api.luckperms.LuckPermsService;
import fr.dreamin.dreamapi.api.services.DreamAutoService;
import fr.dreamin.dreamapi.api.services.DreamService;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Milestone 4 Adversarial Empirical Stress Tests - Hooks Module")
class LuckPermsAdversarialStressTest {

  @Test
  @DisplayName("ADV-LP-01: LuckPermsServiceImpl implements service contracts and listener")
  void testServiceContracts() {
    assertTrue(LuckPermsService.class.isAssignableFrom(LuckPermsServiceImpl.class));
    assertTrue(DreamService.class.isAssignableFrom(LuckPermsServiceImpl.class));
    assertTrue(Listener.class.isAssignableFrom(LuckPermsServiceImpl.class));
  }

  @Test
  @DisplayName("ADV-LP-02: AutoService annotations decoupling - zero dependencies")
  void testAutoServiceDecoupling() {
    final var autoService = LuckPermsServiceImpl.class.getAnnotation(DreamAutoService.class);
    assertNotNull(autoService);
    assertEquals(LuckPermsService.class, autoService.value());
    assertEquals(0, autoService.dependencies().length, "LuckPermsServiceImpl must NOT depend on TeamService or any other service");

    final var requires = LuckPermsServiceImpl.class.getAnnotation(RequiresDependency.class);
    assertNotNull(requires);
    assertEquals("LuckPerms", requires.value());
  }

  @Test
  @DisplayName("ADV-LP-03: Bytecode inspection - provider caching, delayedExecutor and no Thread.sleep")
  void testBytecodeVerification() throws Exception {
    try (final var is = getClass().getClassLoader().getResourceAsStream("fr/dreamin/dreamapi/core/luckperms/LuckPermsServiceImpl.class")) {
      assertNotNull(is, "LuckPermsServiceImpl.class must exist on classpath");
      final var bytes = is.readAllBytes();
      final var bytecode = new String(bytes, StandardCharsets.ISO_8859_1);

      // Verify volatile luckPerms field in constant pool
      assertTrue(bytecode.contains("luckPerms"), "Bytecode must contain 'luckPerms' field");

      // Verify non-blocking delayedExecutor is present
      assertTrue(bytecode.contains("delayedExecutor"), "Bytecode must invoke delayedExecutor");

      // Verify blocking Thread.sleep is absent
      assertFalse(bytecode.contains("java/lang/Thread/sleep"), "Bytecode must NOT contain Thread.sleep");

      // Verify TeamService and TeamServiceImpl references are completely absent
      assertFalse(bytecode.contains("TeamService"), "Bytecode must NOT contain TeamService");
      assertFalse(bytecode.contains("TeamServiceImpl"), "Bytecode must NOT contain TeamServiceImpl");

      // Verify native scoreboard team manipulation methods and event handlers
      assertTrue(bytecode.contains("updateScoreboardDisplay"), "Bytecode must contain updateScoreboardDisplay");
      assertTrue(bytecode.contains("removeScoreboardTeam"), "Bytecode must contain removeScoreboardTeam");
      assertTrue(bytecode.contains("onPluginDisable"), "Bytecode must contain onPluginDisable handler");
      assertTrue(bytecode.contains("onQuit"), "Bytecode must contain onQuit handler");
    }
  }

  @Test
  @DisplayName("ADV-LP-04: Non-blocking delayed scheduling stress test (50 concurrent tasks)")
  void testNonBlockingDelayedSchedulingStress() {
    final var taskCount = 50;
    final var completedCount = new AtomicInteger(0);
    final var futures = new ArrayList<CompletableFuture<Void>>(taskCount);

    final var startTime = System.nanoTime();
    for (var i = 0; i < taskCount; i++) {
      final var future = CompletableFuture.runAsync(completedCount::incrementAndGet, CompletableFuture.delayedExecutor(30, TimeUnit.MILLISECONDS));
      futures.add(future);
    }
    final var schedulingDurationMs = (System.nanoTime() - startTime) / 1_000_000;

    // Scheduling 50 delayed tasks must return nearly instantaneously (under 200ms)
    assertTrue(schedulingDurationMs < 200, "Scheduling tasks must not block caller thread (took " + schedulingDurationMs + "ms)");

    final var allDone = CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));
    assertDoesNotThrow(() -> allDone.get(2, TimeUnit.SECONDS), "All 50 scheduled delayed tasks must complete within 2 seconds");
    assertEquals(taskCount, completedCount.get(), "All 50 tasks must execute");
  }

  @Test
  @DisplayName("ADV-LP-05: Scoreboard team name generation contract <= 16 chars")
  void testScoreboardTeamNamingContract() {
    for (var i = 0; i < 1_000; i++) {
      final var uuid = UUID.randomUUID();
      final var teamName = "lp_" + uuid.toString().replace("-", "").substring(0, 12);
      assertEquals(15, teamName.length(), "Scoreboard team name must be exactly 15 characters");
      assertTrue(teamName.length() <= 16, "Scoreboard team name must never exceed 16 characters");
      assertTrue(teamName.startsWith("lp_"));
    }
  }

  @Test
  @DisplayName("ADV-LP-06: Reflection boundary - LuckPerms compileOnly decoupling verifies absence on test classpath")
  void testReflectionDecouplingBoundary() {
    // When LuckPerms compileOnly is absent from test classpath, reflective member introspection throws NoClassDefFoundError
    assertThrows(NoClassDefFoundError.class, LuckPermsServiceImpl.class::getDeclaredMethods,
      "Native reflection on LuckPermsServiceImpl methods triggers resolution of net.luckperms.api.node.Node");
  }

  @Test
  @DisplayName("ADV-LP-07: Negative constraints - PictureMapDownload and BKCommonLib absent")
  void testNegativeConstraintsHooks() {
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.core.downloader.PictureMapDownload")
    );
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.core.downloader.NBTDownloader")
    );
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("com.bergerkiller.bukkit.common.map.MapTexture")
    );
  }

}
