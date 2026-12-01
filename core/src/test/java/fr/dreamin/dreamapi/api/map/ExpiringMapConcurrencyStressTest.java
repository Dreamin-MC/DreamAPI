package fr.dreamin.dreamapi.api.map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ExpiringMap Concurrency Stress Tests (Adversarial Empirical Challenge)")
class ExpiringMapConcurrencyStressTest {

  @Test
  @DisplayName("Stress Test 1: Heavy multi-thread competition on putIfAbsent for absent keys")
  void testConcurrentPutIfAbsentContention() throws InterruptedException {
    final var map = new ExpiringMap<String, String>();
    final var threadCount = 32;
    final var rounds = 100;
    final var executor = Executors.newFixedThreadPool(threadCount);

    try {
      for (var round = 0; round < rounds; round++) {
        final var key = "contention-key-" + round;
        final var barrier = new CyclicBarrier(threadCount);
        final var nullCount = new AtomicInteger();
        final var winnerValue = new AtomicReference<String>();
        final var returnedValues = new CopyOnWriteArrayList<String>();
        final var errors = new CopyOnWriteArrayList<Throwable>();
        final var latch = new CountDownLatch(threadCount);

        for (var t = 0; t < threadCount; t++) {
          final var value = "val-" + round + "-" + t;
          executor.submit(() -> {
            try {
              barrier.await();
              final var res = map.putIfAbsent(key, value, Duration.ofSeconds(30));
              if (res == null) {
                nullCount.incrementAndGet();
                winnerValue.set(value);
              } else
                returnedValues.add(res);
            } catch (final Throwable e) {
              errors.add(e);
            } finally {
              latch.countDown();
            }
          });
        }

        final var finished = latch.await(5, TimeUnit.SECONDS);
        assertTrue(finished, "Round " + round + " timed out");
        assertTrue(errors.isEmpty(), "Round " + round + " encountered errors: " + errors);

        assertEquals(1, nullCount.get(), "Round " + round + ": Exactly one thread must receive null");
        assertEquals(threadCount - 1, returnedValues.size(), "Round " + round + ": Exactly 31 threads must receive non-null");

        final var winner = winnerValue.get();
        assertNotNull(winner, "Round " + round + ": Winner value must not be null");

        for (final var val : returnedValues)
          assertEquals(winner, val, "Round " + round + ": All losing threads must receive winner value");

        assertEquals(winner, map.get(key), "Round " + round + ": Map must store winner value");
      }

      assertEquals(rounds, map.size());
    } finally {
      executor.shutdown();
      map.shutdown();
    }
  }

  @Test
  @DisplayName("Stress Test 2: Concurrent putIfAbsent on key expiring during competition")
  void testConcurrentPutIfAbsentOnExpiringKey() throws InterruptedException {
    final var expiredEvents = new AtomicInteger();
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(10), (_, _) -> expiredEvents.incrementAndGet());
    final var threadCount = 24;
    final var rounds = 40;
    final var executor = Executors.newFixedThreadPool(threadCount);

    try {
      for (var round = 0; round < rounds; round++) {
        final var key = "expiring-race-" + round;
        map.put(key, "initial-" + round, Duration.ofMillis(20));

        // Wait for expiration
        Thread.sleep(30);

        final var barrier = new CyclicBarrier(threadCount);
        final var nullCount = new AtomicInteger();
        final var winnerValue = new AtomicReference<String>();
        final var nonNullResults = new CopyOnWriteArrayList<String>();
        final var errors = new CopyOnWriteArrayList<Throwable>();
        final var latch = new CountDownLatch(threadCount);

        for (var t = 0; t < threadCount; t++) {
          final var value = "fresh-" + round + "-" + t;
          executor.submit(() -> {
            try {
              barrier.await();
              final var res = map.putIfAbsent(key, value, Duration.ofSeconds(30));
              if (res == null) {
                nullCount.incrementAndGet();
                winnerValue.set(value);
              } else
                nonNullResults.add(res);
            } catch (final Throwable e) {
              errors.add(e);
            } finally {
              latch.countDown();
            }
          });
        }

        final var finished = latch.await(5, TimeUnit.SECONDS);
        assertTrue(finished, "Round " + round + " timed out");
        assertTrue(errors.isEmpty(), "Round " + round + " encountered errors: " + errors);

        assertEquals(1, nullCount.get(), "Round " + round + ": Exactly one thread must replace the expired entry");
        assertEquals(threadCount - 1, nonNullResults.size(), "Round " + round + ": Remaining threads must receive winner value");

        final var winner = winnerValue.get();
        assertNotNull(winner);
        for (final var res : nonNullResults)
          assertEquals(winner, res, "Round " + round + ": Return value mismatch");

        assertEquals(winner, map.get(key));
      }

      assertTrue(expiredEvents.get() >= rounds, "Expiry listener must fire for all expired rounds");
    } finally {
      executor.shutdown();
      map.shutdown();
    }
  }

  @Test
  @DisplayName("Stress Test 3: Removal listener conditional remove prevents evicting new replacement")
  void testRemovalListenerDoesNotEvictReplacementUnderChurn() throws InterruptedException {
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(10));
    final var threadCount = 12;
    final var iterations = 100;
    final var prematureEvictions = new AtomicInteger();
    final var errors = new CopyOnWriteArrayList<Throwable>();
    final var executor = Executors.newFixedThreadPool(threadCount);
    final var latch = new CountDownLatch(threadCount);

    for (var t = 0; t < threadCount; t++) {
      final var threadId = t;
      executor.submit(() -> {
        try {
          for (var i = 0; i < iterations; i++) {
            final var key = "churn-key-" + (i % 10);

            // Step 1: Put short-lived entry
            map.put(key, "short-" + threadId + "-" + i, Duration.ofMillis(10));

            // Wait for expiration
            Thread.sleep(15);

            // Step 2: Immediately replace with long-lived entry
            final var replacement = "long-" + threadId + "-" + i;
            map.put(key, replacement, Duration.ofMinutes(5));

            // Step 3: Trigger cleanup concurrently
            if (i % 4 == 0)
              map.cleanupExpiredNow();

            // Step 4: Verify that replacement is never null or prematurely evicted
            final var current = map.get(key);
            if (current == null)
              prematureEvictions.incrementAndGet();
          }
        } catch (final Throwable e) {
          errors.add(e);
        } finally {
          latch.countDown();
        }
      });
    }

    final var completed = latch.await(20, TimeUnit.SECONDS);
    executor.shutdown();
    assertTrue(completed, "Churn test timed out");
    assertTrue(errors.isEmpty(), "Encountered errors: " + errors);
    assertEquals(0, prematureEvictions.get(), "Replacement entries were prematurely evicted!");

    map.shutdown();
  }

  @Test
  @DisplayName("Stress Test 4: Targeted race between removal listener and putIfAbsent replacement")
  void testTargetedRemovalListenerVsPutIfAbsentRace() throws InterruptedException {
    final var evictionCount = new AtomicInteger();
    final var map = new ExpiringMap<String, String>(Duration.ofMillis(10), (_, _) -> evictionCount.incrementAndGet());
    final var rounds = 80;
    final var executor = Executors.newFixedThreadPool(2);

    try {
      for (var r = 0; r < rounds; r++) {
        final var key = "target-race-" + r;
        final var oldVal = "old-" + r;
        map.put(key, oldVal, Duration.ofMillis(15));

        // Wait until it expires
        Thread.sleep(20);

        final var newVal = "new-" + r;
        final var barrier = new CyclicBarrier(2);
        final var errors = new CopyOnWriteArrayList<Throwable>();
        final var latch = new CountDownLatch(2);

        executor.submit(() -> {
          try {
            barrier.await();
            map.cleanupExpiredNow();
          } catch (final Throwable e) {
            errors.add(e);
          } finally {
            latch.countDown();
          }
        });

        executor.submit(() -> {
          try {
            barrier.await();
            map.putIfAbsent(key, newVal, Duration.ofMinutes(10));
          } catch (final Throwable e) {
            errors.add(e);
          } finally {
            latch.countDown();
          }
        });

        assertTrue(latch.await(3, TimeUnit.SECONDS));
        assertTrue(errors.isEmpty(), "Round " + r + " had errors: " + errors);

        // The new entry must be present and must NOT have been evicted
        final var current = map.get(key);
        assertEquals(newVal, current, "Round " + r + ": New value must be present, but was evicted or missing");
      }
    } finally {
      executor.shutdown();
      map.shutdown();
    }
  }

  @Test
  @DisplayName("Stress Test 5: Mixed operations hammer (put, putIfAbsent, renewExpiry, remove, get)")
  void testMixedOperationsHammer() throws InterruptedException {
    final var map = new ExpiringMap<Integer, String>(Duration.ofMillis(20));
    final var threads = 12;
    final var opsPerThread = 400;
    final var executor = Executors.newFixedThreadPool(threads);
    final var latch = new CountDownLatch(threads);
    final var errors = new CopyOnWriteArrayList<Throwable>();

    for (var t = 0; t < threads; t++) {
      final var threadId = t;
      executor.submit(() -> {
        try {
          for (var i = 0; i < opsPerThread; i++) {
            final var key = i % 30;
            final var op = (threadId + i) % 5;
            switch (op) {
              case 0 -> map.put(key, "v" + threadId + "-" + i, Duration.ofMillis(100));
              case 1 -> map.putIfAbsent(key, "pia" + threadId + "-" + i, Duration.ofMillis(100));
              case 2 -> map.get(key);
              case 3 -> map.renewExpiry(key, Duration.ofMillis(150));
              case 4 -> map.remove(key);
              default -> {}
            }
          }
        } catch (final Throwable e) {
          errors.add(e);
        } finally {
          latch.countDown();
        }
      });
    }

    final var completed = latch.await(10, TimeUnit.SECONDS);
    executor.shutdown();
    assertTrue(completed, "Mixed operations hammer timed out");
    assertTrue(errors.isEmpty(), "Mixed operations encountered errors: " + errors);

    map.shutdown();
  }
}
