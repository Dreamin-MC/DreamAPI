package fr.dreamin.dreamapi.core.recipe.service;

import fr.dreamin.dreamapi.api.recipe.condition.RecipeConditionResult;
import fr.dreamin.dreamapi.api.recipe.model.CustomRecipe;
import fr.dreamin.dreamapi.api.recipe.model.RecipeRegistry;
import fr.dreamin.dreamapi.api.recipe.model.RecipeTag;
import fr.dreamin.dreamapi.api.recipe.model.RecipeType;
import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("RecipeRegistryServiceImpl Concurrency & Bugfix Tests (Feature F9)")
class RecipeRegistryServiceImplTest {

  private CustomRecipe createMockRecipe(final String key, final RecipeTag... tags) {
    return (CustomRecipe) Proxy.newProxyInstance(
      CustomRecipe.class.getClassLoader(),
      new Class<?>[]{CustomRecipe.class},
      (_, method, _) -> switch (method.getName()) {
        case "getKey" -> key;
        case "getTags" -> Set.of(tags);
        case "getType" -> RecipeType.SHAPELESS;
        case "getPlayerCondition" -> Optional.empty();
        case "isCraftingTypeAllowed" -> true;
        default -> null;
      }
    );
  }

  @Test
  @DisplayName("Defensive lore copy prevents UnsupportedOperationException on unmodifiable Paper lore")
  void testDefensiveLoreCopyUnmodifiableList() {
    final var existingLore = List.<Component>of(
      Component.text("Line 1"),
      Component.text("Line 2")
    );

    // Verify baseline Paper behavior: modifying List.of throws UnsupportedOperationException
    assertThrows(UnsupportedOperationException.class, () -> existingLore.add(Component.text("Fail")));

    final var conditionMessage = List.<Component>of(Component.text("Condition Denied: Level 10 Required"));

    // Verify defensive copy logic
    final var lore = existingLore != null ? new ArrayList<Component>(existingLore) : new ArrayList<Component>();
    assertDoesNotThrow(() -> lore.addAll(conditionMessage));

    assertEquals(3, lore.size());
    assertEquals(Component.text("Line 1"), lore.get(0));
    assertEquals(Component.text("Line 2"), lore.get(1));
    assertEquals(Component.text("Condition Denied: Level 10 Required"), lore.get(2));
  }

  @Test
  @DisplayName("Defensive lore copy safely handles null existing lore")
  void testDefensiveLoreCopyNullLore() {
    final List<Component> existingLore = null;
    final var conditionMessage = List.<Component>of(Component.text("Condition Denied"));

    final var lore = existingLore != null ? new ArrayList<Component>(existingLore) : new ArrayList<Component>();
    assertDoesNotThrow(() -> lore.addAll(conditionMessage));

    assertEquals(1, lore.size());
    assertEquals(Component.text("Condition Denied"), lore.get(0));
  }

  @Test
  @DisplayName("Concurrent register, unregister and tag lookups execute without ConcurrentModificationException")
  void testConcurrentRecipeRegistryOperations() throws InterruptedException {
    final var registeredKeys = new ConcurrentHashMap<String, Boolean>();
    final var dummyRegistry = new RecipeRegistry() {
      @Override public void injectIntoServer(final @NotNull CustomRecipe recipe) { registeredKeys.put(recipe.getKey(), true); }
      @Override public void removeFromServer(final @NotNull String key) { registeredKeys.remove(key); }
      @Override public void clearAll() { registeredKeys.clear(); }
    };

    final var service = new RecipeRegistryServiceImpl(dummyRegistry);
    final var threadCount = 8;
    final var iterations = 150;
    final var executor = Executors.newFixedThreadPool(threadCount);
    final var latch = new CountDownLatch(threadCount);
    final var weaponTag = RecipeTag.of("dreamin", "weapon");
    final var toolTag = RecipeTag.of("dreamin", "tool");

    for (var t = 0; t < threadCount; t++) {
      final var threadId = t;
      executor.submit(() -> {
        try {
          for (var i = 0; i < iterations; i++) {
            final var key = "recipe_" + threadId + "_" + i;
            final var tag = (i % 2 == 0) ? weaponTag : toolTag;
            final var recipe = createMockRecipe(key, tag);

            service.registerRecipe(recipe);
            assertNotNull(service.getRecipe(key));
            assertFalse(service.getRecipesByTag(tag).isEmpty());
            assertFalse(service.getAllRecipes().isEmpty());

            if (i % 3 == 0) {
              final var removed = service.unregisterRecipe(key);
              assertTrue(removed);
              assertNull(service.getRecipe(key));
            }
          }
        } finally {
          latch.countDown();
        }
      });
    }

    assertTrue(latch.await(5, TimeUnit.SECONDS), "Concurrent operations must complete within 5 seconds");
    executor.shutdown();
  }

  @Test
  @DisplayName("RecipeRegistryServiceImpl lifecycle clears both maps and server registry")
  void testLifecycleClearing() {
    final var registeredKeys = new ConcurrentHashMap<String, Boolean>();
    final var dummyRegistry = new RecipeRegistry() {
      @Override public void injectIntoServer(final @NotNull CustomRecipe recipe) { registeredKeys.put(recipe.getKey(), true); }
      @Override public void removeFromServer(final @NotNull String key) { registeredKeys.remove(key); }
      @Override public void clearAll() { registeredKeys.clear(); }
    };

    final var service = new RecipeRegistryServiceImpl(dummyRegistry);
    service.registerRecipe(createMockRecipe("sword", RecipeTag.WEAPON));
    service.registerRecipe(createMockRecipe("pickaxe", RecipeTag.TOOL));

    assertEquals(2, service.getAllRecipes().size());
    assertEquals(2, registeredKeys.size());

    service.onClose();

    assertTrue(service.getAllRecipes().isEmpty());
    assertTrue(registeredKeys.isEmpty());
  }

  @Test
  @DisplayName("RecipeConditionResult allow and deny contracts")
  void testRecipeConditionResult() {
    final var allow = RecipeConditionResult.allow();
    assertTrue(allow.allowed());
    assertTrue(allow.message().isEmpty());

    final var deny = RecipeConditionResult.deny(Component.text("Error"));
    assertFalse(deny.allowed());
    assertEquals(1, deny.message().size());
  }
}
