package fr.dreamin.dreamapi.core.world;

import com.flowpowered.nbt.CompoundMap;
import com.flowpowered.nbt.CompoundTag;
import com.flowpowered.nbt.IntArrayTag;
import com.flowpowered.nbt.ListTag;
import com.flowpowered.nbt.StringTag;
import com.flowpowered.nbt.stream.NBTOutputStream;
import fr.dreamin.dreamapi.api.services.DreamAutoService;
import fr.dreamin.dreamapi.api.services.DreamService;
import fr.dreamin.dreamapi.api.world.model.FlatWorldLayer;
import fr.dreamin.dreamapi.api.world.model.WorldDefinition;
import fr.dreamin.dreamapi.api.world.service.WorldService;
import fr.dreamin.dreamapi.core.world.downloader.NBTDownloader;
import fr.dreamin.dreamapi.core.world.service.WorldServiceImpl;
import org.bukkit.World;
import org.bukkit.WorldType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Milestone 4 Adversarial Empirical Stress Tests - World Module")
class WorldAdversarialStressTest {

  @Test
  @DisplayName("ADV-W-01: WorldDefinition boundary conditions and validation")
  void testWorldDefinitionBoundaries() {
    assertThrows(IllegalArgumentException.class, () -> FlatWorldLayer.of("minecraft:stone", 0));
    assertThrows(IllegalArgumentException.class, () -> FlatWorldLayer.of("minecraft:stone", -10));

    final var layer = FlatWorldLayer.of("minecraft:bedrock", 1);
    assertEquals("minecraft:bedrock", layer.getBlock());
    assertEquals(1, layer.getHeight());

    final var emptyLayers = Collections.<FlatWorldLayer>emptyList();
    final var builderEmpty = WorldDefinition.builder("empty_layers")
      .type(WorldType.FLAT)
      .flatWorld("minecraft:plains", emptyLayers);
    assertThrows(IllegalArgumentException.class, builderEmpty::build);

    final var validLayers = List.of(layer);
    final var builderNullBiome = WorldDefinition.builder("null_biome")
      .type(WorldType.FLAT)
      .flatWorld("   ", validLayers);
    assertThrows(IllegalArgumentException.class, builderNullBiome::build);

    final var mutableList = new ArrayList<FlatWorldLayer>();
    mutableList.add(layer);
    final var def = WorldDefinition.builder("immutable_check")
      .flatWorld("minecraft:plains", mutableList)
      .build();

    assertThrows(UnsupportedOperationException.class, () -> def.getFlatWorldLayers().add(FlatWorldLayer.of("minecraft:dirt", 2)));
  }

  @Test
  @DisplayName("ADV-W-02: WorldDefinition high-scale layers stress test")
  void testWorldDefinitionHighScaleLayers() {
    final var layers = new ArrayList<FlatWorldLayer>(1000);
    for (var i = 1; i <= 1000; i++)
      layers.add(FlatWorldLayer.of("minecraft:layer_" + i, 1));

    final var def = WorldDefinition.builder("stress_flat")
      .flatWorld("minecraft:plains", layers, true, true)
      .build();

    final var json = def.getGeneratorSettingsJson();
    assertNotNull(json);
    assertTrue(json.contains("minecraft:layer_1"));
    assertTrue(json.contains("minecraft:layer_1000"));
    assertTrue(json.contains("\"lakes\""));
    assertTrue(json.contains("\"features\""));
  }

  @Test
  @DisplayName("ADV-W-03: NBTDownloader structure validation boundary tests")
  void testNBTDownloaderStructureValidationBoundaries(@TempDir Path tempDir) throws Exception {
    final var validateMethod = getValidateStructureMethod();

    // 1. Max boundary: 64, 255, 64 must PASS
    final var validMaxFile = tempDir.resolve("valid_max.nbt").toFile();
    writeStructureNbt(validMaxFile, new int[]{64, 255, 64});
    assertDoesNotThrow(() -> validateMethod.invoke(null, validMaxFile));

    // 2. Over boundary X: 65, 255, 64 must FAIL
    final var overXFile = tempDir.resolve("over_x.nbt").toFile();
    writeStructureNbt(overXFile, new int[]{65, 255, 64});
    final var exX = assertThrows(InvocationTargetException.class, () -> validateMethod.invoke(null, overXFile));
    assertInstanceOf(IllegalArgumentException.class, exX.getCause());

    // 3. Over boundary Y: 64, 256, 64 must FAIL
    final var overYFile = tempDir.resolve("over_y.nbt").toFile();
    writeStructureNbt(overYFile, new int[]{64, 256, 64});
    final var exY = assertThrows(InvocationTargetException.class, () -> validateMethod.invoke(null, overYFile));
    assertInstanceOf(IllegalArgumentException.class, exY.getCause());

    // 4. Over boundary Z: 64, 255, 65 must FAIL
    final var overZFile = tempDir.resolve("over_z.nbt").toFile();
    writeStructureNbt(overZFile, new int[]{64, 255, 65});
    final var exZ = assertThrows(InvocationTargetException.class, () -> validateMethod.invoke(null, overZFile));
    assertInstanceOf(IllegalArgumentException.class, exZ.getCause());

    // 5. Zero dimension: 0, 10, 10 must FAIL
    final var zeroXFile = tempDir.resolve("zero_x.nbt").toFile();
    writeStructureNbt(zeroXFile, new int[]{0, 10, 10});
    final var exZero = assertThrows(InvocationTargetException.class, () -> validateMethod.invoke(null, zeroXFile));
    assertInstanceOf(IllegalArgumentException.class, exZero.getCause());
  }

  @Test
  @DisplayName("ADV-W-04: NBTDownloader missing tags and malformed payload tests")
  void testNBTDownloaderMalformedPayloads(@TempDir Path tempDir) throws Exception {
    final var validateMethod = getValidateStructureMethod();

    // Missing palette tag
    final var missingPaletteFile = tempDir.resolve("no_palette.nbt").toFile();
    writeRawNbt(missingPaletteFile, map -> {
      map.put(new IntArrayTag("size", new int[]{10, 10, 10}));
      map.put(new ListTag<>("blocks", CompoundTag.class, Collections.emptyList()));
    });
    final var exMissing = assertThrows(InvocationTargetException.class, () -> validateMethod.invoke(null, missingPaletteFile));
    assertInstanceOf(IllegalArgumentException.class, exMissing.getCause());

    // Size tag with wrong length (2 instead of 3)
    final var wrongSizeLenFile = tempDir.resolve("wrong_size_len.nbt").toFile();
    writeRawNbt(wrongSizeLenFile, map -> {
      map.put(new IntArrayTag("size", new int[]{10, 10}));
      map.put(new ListTag<>("blocks", CompoundTag.class, Collections.emptyList()));
      map.put(new ListTag<>("palette", CompoundTag.class, Collections.emptyList()));
    });
    final var exLen = assertThrows(InvocationTargetException.class, () -> validateMethod.invoke(null, wrongSizeLenFile));
    assertInstanceOf(IllegalArgumentException.class, exLen.getCause());

    // Size tag wrong type (StringTag instead of IntArrayTag)
    final var wrongTypeFile = tempDir.resolve("wrong_type.nbt").toFile();
    writeRawNbt(wrongTypeFile, map -> {
      map.put(new StringTag("size", "10,10,10"));
      map.put(new ListTag<>("blocks", CompoundTag.class, Collections.emptyList()));
      map.put(new ListTag<>("palette", CompoundTag.class, Collections.emptyList()));
    });
    final var exType = assertThrows(InvocationTargetException.class, () -> validateMethod.invoke(null, wrongTypeFile));
    assertInstanceOf(IllegalArgumentException.class, exType.getCause());

    // Corrupted file (random non-gzip bytes)
    final var corruptedFile = tempDir.resolve("corrupted.nbt").toFile();
    Files.write(corruptedFile.toPath(), new byte[]{0x12, 0x34, 0x56, 0x78});
    final var exCorrupt = assertThrows(InvocationTargetException.class, () -> validateMethod.invoke(null, corruptedFile));
    assertInstanceOf(IOException.class, exCorrupt.getCause());
  }

  @Test
  @DisplayName("ADV-W-05: NBTDownloader clearFolder deep hierarchy and edge cases")
  void testClearFolderDeepHierarchy(@TempDir Path tempDir) throws IOException {
    final var nonExistent = tempDir.resolve("does_not_exist");
    assertDoesNotThrow(() -> NBTDownloader.clearFolder(nonExistent.toString()));

    // Create a 5-level deep directory tree with files
    var current = tempDir.resolve("root_dir");
    Files.createDirectories(current);
    for (var i = 0; i < 5; i++) {
      current = current.resolve("level_" + i);
      Files.createDirectories(current);
      for (var f = 0; f < 3; f++)
        Files.writeString(current.resolve("file_" + f + ".dat"), "data_" + f);
    }

    final var baseDir = tempDir.resolve("root_dir");
    assertTrue(Files.exists(baseDir));

    NBTDownloader.clearFolder(baseDir.toString());

    assertTrue(Files.exists(baseDir), "Target folder itself must be preserved");
    try (final var stream = Files.list(baseDir)) {
      assertEquals(0, stream.count(), "Target folder must be completely empty");
    }
  }

  @Test
  @DisplayName("ADV-W-06: Verify complete elimination of Game and Team classes from world")
  void testGameAndTeamClassesElimination() {
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.api.game.service.GameService")
    );
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.api.game.model.GameState")
    );
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.api.game.model.MiniGame")
    );
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.api.game.model.MiniGameState")
    );
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.api.team.service.TeamService")
    );
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.core.game.service.GameServiceImpl")
    );
    assertThrows(ClassNotFoundException.class, () ->
      Class.forName("fr.dreamin.dreamapi.core.team.service.TeamServiceImpl")
    );
  }

  @Test
  @DisplayName("ADV-W-07: WorldServiceImpl class contract and auto service annotation")
  void testWorldServiceImplContracts() {
    final var autoService = WorldServiceImpl.class.getAnnotation(DreamAutoService.class);
    assertNotNull(autoService);
    assertEquals(WorldService.class, autoService.value());
    assertEquals(0, autoService.dependencies().length);

    assertTrue(WorldService.class.isAssignableFrom(WorldServiceImpl.class));
    assertTrue(DreamService.class.isAssignableFrom(WorldServiceImpl.class));
  }

  // =========================================================================
  // HELPER METHODS
  // =========================================================================

  private Method getValidateStructureMethod() throws NoSuchMethodException {
    final var method = NBTDownloader.class.getDeclaredMethod("validateStructureFile", File.class);
    method.setAccessible(true);
    return method;
  }

  private void writeStructureNbt(final File file, final int[] size) throws IOException {
    writeRawNbt(file, map -> {
      map.put(new IntArrayTag("size", size));
      map.put(new ListTag<>("blocks", CompoundTag.class, Collections.emptyList()));
      map.put(new ListTag<>("palette", CompoundTag.class, Collections.emptyList()));
    });
  }

  private void writeRawNbt(final File file, final Consumer<CompoundMap> consumer) throws IOException {
    final var map = new CompoundMap();
    consumer.accept(map);
    final var root = new CompoundTag("", map);

    try (final var fos = new FileOutputStream(file);
         final var gzos = new GZIPOutputStream(fos);
         final var nbtOut = new NBTOutputStream(gzos, false)) {
      nbtOut.writeTag(root);
    }
  }

}
