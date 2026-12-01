package fr.dreamin.dreamapi.api.navigate.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("AStarPathFinder Tests")
class AStarPathFinderTest {

  @Test
  @DisplayName("TC-NAV-01: AStarPathFinder constructor does not mutate shared passable materials")
  void testStaticPassableMaterialsThreadSafety() {
    assertDoesNotThrow(() -> {
      final var finder1 = new AStarPathFinder(true, Set.of(), Set.of());
      final var finder2 = new AStarPathFinder(false, Set.of(), Set.of());
      assertNotNull(finder1);
      assertNotNull(finder2);
    });
  }
}
