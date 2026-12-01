package fr.dreamin.dreamapi.core.world.downloader;

import com.flowpowered.nbt.CompoundMap;
import com.flowpowered.nbt.CompoundTag;
import com.flowpowered.nbt.IntArrayTag;
import com.flowpowered.nbt.ListTag;
import com.flowpowered.nbt.stream.NBTOutputStream;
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
import java.util.Collections;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("NBTDownloader Unit Tests")
class NBTDownloaderTest {

  @Test
  @DisplayName("Should clear folder keeping the root directory intact")
  void testClearFolder(@TempDir Path tempDir) throws IOException {
    final var subDir = tempDir.resolve("subdir");
    Files.createDirectories(subDir);
    final var file1 = tempDir.resolve("file1.txt");
    final var file2 = subDir.resolve("file2.txt");
    Files.writeString(file1, "hello");
    Files.writeString(file2, "world");

    assertTrue(Files.exists(file1));
    assertTrue(Files.exists(file2));

    NBTDownloader.clearFolder(tempDir.toString());

    assertTrue(Files.exists(tempDir));
    assertFalse(Files.exists(file1));
    assertFalse(Files.exists(file2));
    assertFalse(Files.exists(subDir));
  }

  @Test
  @DisplayName("Should validate valid structure NBT file via reflection")
  void testValidateValidStructureFile(@TempDir Path tempDir) throws Exception {
    final var nbtFile = tempDir.resolve("valid_structure.nbt").toFile();
    writeStructureNbt(nbtFile, new int[]{10, 10, 10});

    final var method = getValidateStructureMethod();
    assertDoesNotThrow(() -> method.invoke(null, nbtFile));
  }

  @Test
  @DisplayName("Should reject structure file with invalid negative dimensions")
  void testValidateInvalidStructureDimensions(@TempDir Path tempDir) throws Exception {
    final var nbtFile = tempDir.resolve("invalid_dims.nbt").toFile();
    writeStructureNbt(nbtFile, new int[]{-1, 10, 10});

    final var method = getValidateStructureMethod();
    final var ex = assertThrows(InvocationTargetException.class, () -> method.invoke(null, nbtFile));
    assertInstanceOf(IllegalArgumentException.class, ex.getCause());
  }

  @Test
  @DisplayName("Should reject non-existent file")
  void testValidateNonExistentFile(@TempDir Path tempDir) throws Exception {
    final var nbtFile = tempDir.resolve("non_existent.nbt").toFile();
    final var method = getValidateStructureMethod();
    final var ex = assertThrows(InvocationTargetException.class, () -> method.invoke(null, nbtFile));
    assertInstanceOf(IOException.class, ex.getCause());
  }

  private Method getValidateStructureMethod() throws NoSuchMethodException {
    final var method = NBTDownloader.class.getDeclaredMethod("validateStructureFile", File.class);
    method.setAccessible(true);
    return method;
  }

  private void writeStructureNbt(final File file, final int[] size) throws IOException {
    final var map = new CompoundMap();
    map.put(new IntArrayTag("size", size));
    map.put(new ListTag<>("blocks", CompoundTag.class, Collections.emptyList()));
    map.put(new ListTag<>("palette", CompoundTag.class, Collections.emptyList()));
    final var root = new CompoundTag("", map);

    try (final var fos = new FileOutputStream(file);
         final var gzos = new GZIPOutputStream(fos);
         final var nbtOut = new NBTOutputStream(gzos, false)) {
      nbtOut.writeTag(root);
    }
  }

}
