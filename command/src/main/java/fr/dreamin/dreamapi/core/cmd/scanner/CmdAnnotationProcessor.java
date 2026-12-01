package fr.dreamin.dreamapi.core.cmd.scanner;

import cloud.commandframework.annotations.AnnotationParser;
import fr.dreamin.dreamapi.api.cmd.DreamCmd;
import fr.dreamin.dreamapi.core.dependency.DependencyLoader;
import fr.dreamin.dreamapi.core.service.ServiceAnnotationProcessor;
import lombok.RequiredArgsConstructor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

@RequiredArgsConstructor
public final class CmdAnnotationProcessor {

  private final Map<Class<?>, Object> instanceCache = new HashMap<>();

  private final @NotNull Plugin plugin;
  private final @Nullable AnnotationParser<CommandSender> annotationParser;
  private final @NotNull ServiceAnnotationProcessor serviceManager;
  private final @NotNull Set<Class<?>> preScannedClasses;

  private Logger log;

  // ###############################################################
  // ----------------------- PUBLIC METHODS ------------------------
  // ###############################################################

  public void process() {
    this.log = this.plugin.getLogger();

    if (this.annotationParser == null) {
      this.log.warning("[DreamCmd] AnnotationParser is null, skipping command processing.");
      return;
    }

    final var start = System.currentTimeMillis();

    final var loaded = new AtomicInteger();
    final var failed = new AtomicInteger();

    scanDreamCmdClasses(this.preScannedClasses, loaded, failed);

    final var end = System.currentTimeMillis();

    this.log.info(String.format(
      "[DreamCmd] Loaded %d commands (%d failed) in %dms",
      loaded.get(),
      failed.get(),
      end - start
    ));
  }

  // ###############################################################
  // ------------------------- CMD CLASS ---------------------------
  // ###############################################################

  private void scanDreamCmdClasses(final @NotNull Set<Class<?>> classes, final @NotNull AtomicInteger loaded, final @NotNull AtomicInteger failed) {
    for (final var clazz : classes) {
      try {
        if (!clazz.isAnnotationPresent(DreamCmd.class)) continue;

        if (Modifier.isAbstract(clazz.getModifiers()) || clazz.isInterface()) {
          this.log.fine(String.format("[DreamCmd] Skipping command %s: abstract class or interface.", clazz.getName()));
          continue;
        }

        if (!DependencyLoader.canLoad(clazz)) {
          this.log.info(String.format("[DreamCmd] Skipping command %s: version or dependency requirements not met.", clazz.getName()));
          continue;
        }

        registerCmd(clazz);
        loaded.incrementAndGet();
        this.log.info(String.format("[DreamCmd] Successfully registered command: %s", clazz.getName()));
      } catch (Exception e) {
        failed.incrementAndGet();
        this.log.log(Level.SEVERE, String.format(
          "[DreamCmd] Failed to load command %s",
          clazz.getName()
        ), e);
      }
    }
  }

  // ###############################################################
  // ----------------------- PRIVATE METHODS -----------------------
  // ###############################################################

  private void registerCmd(final @NotNull Class<?> clazz) {
    final var instance = getInstance(clazz);

    if (this.annotationParser != null)
      this.annotationParser.parse(instance);
  }

  private Object getInstance(final @NotNull Class<?> clazz) {
    return this.instanceCache.computeIfAbsent(
      clazz,
      this.serviceManager::createInjectedInstance
    );
  }

}
