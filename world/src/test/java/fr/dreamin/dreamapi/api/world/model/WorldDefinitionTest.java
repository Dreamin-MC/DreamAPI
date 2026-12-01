package fr.dreamin.dreamapi.api.world.model;

import org.bukkit.World;
import org.bukkit.WorldType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("WorldDefinition Unit Tests")
class WorldDefinitionTest {

  @Test
  @DisplayName("Should create normal world definition with default properties")
  void testNormalWorldDefinition() {
    final var def = WorldDefinition.builder("lobby")
      .environment(World.Environment.NORMAL)
      .seed(12345L)
      .generateStructures(false)
      .build();

    assertEquals("lobby", def.getLabel());
    assertEquals(World.Environment.NORMAL, def.getEnvironment());
    assertEquals(WorldType.NORMAL, def.getType());
    assertEquals(12345L, def.getSeed());
    assertFalse(def.isGenerateStructures());
    assertNull(def.getGeneratorSettingsJson());
  }

  @Test
  @DisplayName("Should create void world definition with correct generator settings")
  void testVoidWorldDefinition() {
    final var def = WorldDefinition.builder("void_arena")
      .voidWorld()
      .build();

    assertEquals("void_arena", def.getLabel());
    assertEquals(WorldType.FLAT, def.getType());
    assertEquals("minecraft:the_void", def.getFlatWorldDefaultBiome());
    assertEquals(1, def.getFlatWorldLayers().size());
    assertEquals("minecraft:air", def.getFlatWorldLayers().getFirst().getBlock());
    assertFalse(def.isGenerateStructures());

    final var json = def.getGeneratorSettingsJson();
    assertNotNull(json);
    assertTrue(json.contains("minecraft:the_void"));
    assertTrue(json.contains("minecraft:air"));
  }

  @Test
  @DisplayName("Should build flat world definition with custom layers")
  void testCustomFlatWorldDefinition() {
    final var layers = List.of(
      FlatWorldLayer.of("minecraft:bedrock", 1),
      FlatWorldLayer.of("minecraft:dirt", 2),
      FlatWorldLayer.of("minecraft:grass_block", 1)
    );

    final var def = WorldDefinition.builder("flat_world")
      .flatWorld("minecraft:plains", layers, true, true)
      .build();

    assertEquals(WorldType.FLAT, def.getType());
    assertEquals("minecraft:plains", def.getFlatWorldDefaultBiome());
    assertEquals(3, def.getFlatWorldLayers().size());
    assertTrue(def.isFlatWorldLakes());
    assertTrue(def.isFlatWorldFeatures());

    final var json = def.getGeneratorSettingsJson();
    assertNotNull(json);
    assertTrue(json.contains("minecraft:bedrock"));
    assertTrue(json.contains("minecraft:grass_block"));
  }

  @Test
  @DisplayName("Should throw IllegalArgumentException when flat world has empty layers")
  void testFlatWorldEmptyLayersThrows() {
    final var builder = WorldDefinition.builder("bad_flat")
      .type(WorldType.FLAT)
      .flatWorld("minecraft:plains", Collections.emptyList());

    assertThrows(IllegalArgumentException.class, builder::build);
  }

  @Test
  @DisplayName("Should throw IllegalArgumentException when flat world has blank biome")
  void testFlatWorldBlankBiomeThrows() {
    final var layers = List.of(FlatWorldLayer.of("minecraft:bedrock", 1));
    final var builder = WorldDefinition.builder("bad_biome")
      .type(WorldType.FLAT)
      .flatWorld("   ", layers);

    assertThrows(IllegalArgumentException.class, builder::build);
  }

}
