package fr.dreamin.dreamapi.api.map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ExpiringMap Caffeine Migration Tests (Feature F1)")
class ExpiringMapTest {

  @Test
  @DisplayName("Basic CRUD operations and presence checks")
  void testBasicCrud() {
    final var map = new ExpiringMap<String, String>();

    map.put("k1", "v1", Duration.ofSeconds(10));
    assertTrue(map.containsKey("k1"));
    assertEquals("v1", map.get("k1"));
    assertEquals(1, map.size());
    assertFalse(map.isEmpty());

    final var existing = map.putIfAbsent("k1", "v2", Duration.ofSeconds(10));
    assertEquals("v1", existing);
    assertEquals("v1", map.get("k1"));

    final var absent = map.putIfAbsent("k2", "v2", Duration.ofSeconds(10));
    assertNull(absent);
    assertEquals("v2", map.get("k2"));

    final var removed = map.remove("k1");
    assertEquals("v1", removed);
    assertNull(map.get("k1"));
    assertFalse(map.containsKey("k1"));

    map.clear();
    assertEquals(0, map.size());
    assertTrue(map.isEmpty());
    map.shutdown();
  }

  @Test
  @DisplayName("Entry expiration with TTL eviction")
  void testExpiration() throws InterruptedException {
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(20));

    map.put("fast", "value", Duration.ofMillis(50));
    assertEquals("value", map.get("fast"));

    Thread.sleep(120);

    assertNull(map.get("fast"));
    assertFalse(map.containsKey("fast"));
    assertEquals(0, map.size());
    map.shutdown();
  }

  @Test
  @DisplayName("Expiry listener receives callback upon expiration")
  void testExpiryListener() throws InterruptedException {
    final var expiredCount = new AtomicInteger();
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(20), (k, v) -> expiredCount.incrementAndGet());

    map.put("item1", "val1", Duration.ofMillis(50));
    map.put("item2", "val2", Duration.ofMillis(50));

    Thread.sleep(120);
    map.cleanupExpiredNow();

    assertEquals(2, expiredCount.get());
    map.shutdown();
  }

  @Test
  @DisplayName("Renew expiry extends entry lifetime")
  void testRenewExpiry() throws InterruptedException {
    final var map = new ExpiringMap<String, String>();

    map.put("renewMe", "persisted", Duration.ofMillis(100));
    Thread.sleep(50);

    final var renewed = map.renewExpiry("renewMe", Duration.ofMillis(200));
    assertTrue(renewed);

    Thread.sleep(80);
    // At 130ms, original 100ms TTL would have expired, but renewed gives extra 200ms from t=50ms
    assertEquals("persisted", map.get("renewMe"));

    final var falseRenew = map.renewExpiry("nonExistent", Duration.ofMillis(100));
    assertFalse(falseRenew);
    map.shutdown();
  }

  @Test
  @DisplayName("Snapshot, keySet, and values exclude expired entries")
  void testSnapshotViews() throws InterruptedException {
    final var map = new ExpiringMap<String, String>();

    map.put("alive", "yes", Duration.ofSeconds(5));
    map.put("dying", "no", Duration.ofMillis(40));

    Thread.sleep(80);
    map.cleanupExpiredNow();

    final var snapshot = map.snapshot();
    assertEquals(1, snapshot.size());
    assertTrue(snapshot.containsKey("alive"));
    assertFalse(snapshot.containsKey("dying"));

    final var keys = map.keySet();
    assertTrue(keys.contains("alive"));
    assertFalse(keys.contains("dying"));

    final var values = map.values();
    assertTrue(values.contains("yes"));
    assertFalse(values.contains("no"));
    map.shutdown();
  }

  @Test
  @DisplayName("Concurrent multi-threaded access without corruption")
  void testConcurrentAccess() throws InterruptedException {
    final var map = new ExpiringMap<Integer, String>();
    final var threads = 8;
    final var iterations = 500;
    final var executor = Executors.newFixedThreadPool(threads);
    final var latch = new CountDownLatch(threads);

    for (var t = 0; t < threads; t++) {
      final var threadId = t;
      executor.submit(() -> {
        try {
          for (var i = 0; i < iterations; i++) {
            final var key = (threadId * iterations) + i;
            map.put(key, "val-" + key, Duration.ofMillis(200));
            map.get(key);
            if (i % 2 == 0)
              map.renewExpiry(key, Duration.ofMillis(300));
            if (i % 5 == 0)
              map.remove(key);
          }
        } finally {
          latch.countDown();
        }
      });
    }

    assertTrue(latch.await(5, TimeUnit.SECONDS));
    executor.shutdown();
    map.shutdown();
  }

  @Test
  @DisplayName("Concurrent putIfAbsent guarantees exactly one winner and no lost values")
  void testPutIfAbsentAtomicityConcurrent() throws InterruptedException {
    final var map = new ExpiringMap<String, String>();
    final var threadCount = 16;
    final var rounds = 20;

    for (var round = 0; round < rounds; round++) {
      final var key = "atomicity-round-" + round;
      final var executor = Executors.newFixedThreadPool(threadCount);
      final var startBarrier = new CyclicBarrier(threadCount);
      final var results = new CopyOnWriteArrayList<String>();
      final var nullReturns = new AtomicInteger();

      for (var i = 0; i < threadCount; i++) {
        final var value = "val-" + round + "-" + i;
        executor.submit(() -> {
          try {
            startBarrier.await();
            final var res = map.putIfAbsent(key, value, Duration.ofSeconds(10));
            if (res == null)
              nullReturns.incrementAndGet();
            else
              results.add(res);
          } catch (final Exception e) {
            fail("Thread threw exception during putIfAbsent: " + e.getMessage());
          }
        });
      }

      executor.shutdown();
      assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));

      assertEquals(1, nullReturns.get(), "Round " + round + ": Exactly one thread must receive null");
      assertEquals(threadCount - 1, results.size(), "Round " + round + ": All other threads must receive existing value");

      final var stored = map.get(key);
      assertNotNull(stored, "Round " + round + ": Key must be present");
      for (final var res : results)
        assertEquals(stored, res, "Round " + round + ": Every non-null return must match winner's stored value");
    }

    map.shutdown();
  }

  @Test
  @DisplayName("putIfAbsent atomically replaces expired entries and fires listener")
  void testPutIfAbsentExpiredEntryBehavior() throws InterruptedException {
    final var expiredKeys = new CopyOnWriteArrayList<String>();
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(20), (k, v) -> expiredKeys.add(k));

    map.put("key1", "initial", Duration.ofMillis(40));
    Thread.sleep(80);

    // key1 is now expired, putIfAbsent should treat it as absent, replace it, return null, and notify listener
    final var old = map.putIfAbsent("key1", "fresh", Duration.ofSeconds(10));
    assertNull(old, "putIfAbsent on expired key must return null (indicating successful insertion)");
    assertEquals("fresh", map.get("key1"), "Map must now hold new value");
    assertEquals(1, map.size(), "Map size must be 1");
    assertTrue(expiredKeys.contains("key1"), "Expiry listener must have been notified of expired key");

    map.shutdown();
  }

  @Test
  @DisplayName("Concurrent putIfAbsent on expired entry replaces exactly once")
  void testPutIfAbsentConcurrentOnExpiredEntry() throws InterruptedException {
    final var expiredCount = new AtomicInteger();
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(20), (k, v) -> expiredCount.incrementAndGet());
    final var key = "expired-race-key";

    map.put(key, "oldVal", Duration.ofMillis(40));
    Thread.sleep(80);

    final var threadCount = 12;
    final var executor = Executors.newFixedThreadPool(threadCount);
    final var startBarrier = new CyclicBarrier(threadCount);
    final var results = new CopyOnWriteArrayList<String>();
    final var nullReturns = new AtomicInteger();

    for (var i = 0; i < threadCount; i++) {
      final var val = "newVal-" + i;
      executor.submit(() -> {
        try {
          startBarrier.await();
          final var res = map.putIfAbsent(key, val, Duration.ofSeconds(10));
          if (res == null)
            nullReturns.incrementAndGet();
          else
            results.add(res);
        } catch (final Exception e) {
          fail("Thread threw exception during putIfAbsent: " + e.getMessage());
        }
      });
    }

    executor.shutdown();
    assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));

    assertEquals(1, nullReturns.get(), "Exactly one thread must replace the expired entry and receive null");
    assertEquals(threadCount - 1, results.size(), "All other threads must receive winner's new value");
    assertEquals(1, expiredCount.get(), "Expiry listener must fire exactly once for the expired entry");

    final var stored = map.get(key);
    assertNotNull(stored);
    for (final var res : results)
      assertEquals(stored, res);

    map.shutdown();
  }

  @Test
  @DisplayName("Removal listener does not evict new replacement entry upon concurrent update")
  void testRemovalListenerDoesNotEvictNewEntry() throws InterruptedException {
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(20));

    map.put("raceKey", "oldVal", Duration.ofMillis(40));
    Thread.sleep(60);

    // Replace immediately with fresh value
    map.put("raceKey", "newVal", Duration.ofSeconds(10));

    // Force cleanup or sleep to allow any pending Caffeine eviction listener to run
    map.cleanupExpiredNow();
    Thread.sleep(50);

    assertEquals("newVal", map.get("raceKey"), "Replacement entry must not be evicted by old entry's listener");
    assertEquals(1, map.size(), "Size must remain 1");
    assertTrue(map.getRemaining("raceKey").toMillis() > 1000, "TTL must reflect new entry");

    map.shutdown();
  }

  @Test
  @DisplayName("Constructor enforces positive cleanupInterval and stores it")
  void testCleanupIntervalConstructorAndValidation() {
    assertThrows(IllegalArgumentException.class, () -> new ExpiringMap<String, String>(Duration.ZERO));
    assertThrows(IllegalArgumentException.class, () -> new ExpiringMap<String, String>(Duration.ofMillis(-10)));
    assertThrows(IllegalArgumentException.class, () -> new ExpiringMap<String, String>(Duration.ZERO, (k, v) -> {}));

    final var map = new ExpiringMap<String, String>(Duration.ofMillis(250));
    assertEquals(Duration.ofMillis(250), map.getCleanupInterval());
    map.shutdown();

    final var defaultMap = new ExpiringMap<String, String>();
    assertEquals(Duration.ofMillis(500), defaultMap.getCleanupInterval());
    defaultMap.shutdown();
  }

  @Test
  @DisplayName("Background cleanup automatically purges expired entries at cleanupInterval without get() calls")
  void testAutomaticBackgroundCleanupInterval() throws InterruptedException {
    final var expiredCount = new AtomicInteger();
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(30), (k, v) -> expiredCount.incrementAndGet());

    map.put("auto1", "v1", Duration.ofMillis(50));
    map.put("auto2", "v2", Duration.ofMillis(50));

    // Wait 150ms for automatic background cleanup task to run (at 30ms interval)
    Thread.sleep(150);

    assertEquals(2, expiredCount.get(), "Background task must have automatically purged expired entries");
    map.shutdown();
  }
}
