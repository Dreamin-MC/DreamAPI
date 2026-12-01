package fr.dreamin.dreamapi.core.lang.service;

import fr.dreamin.dreamapi.api.DreamAPI;
import fr.dreamin.dreamapi.api.config.Configurations;
import fr.dreamin.dreamapi.api.lang.event.LangUpdateEvent;
import fr.dreamin.dreamapi.api.lang.model.LangFile;
import fr.dreamin.dreamapi.api.lang.service.LangService;
import fr.dreamin.dreamapi.api.lang.utils.LangUtils;
import fr.dreamin.dreamapi.api.services.DreamAutoService;
import fr.dreamin.dreamapi.api.services.DreamService;
import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.minimessage.translation.MiniMessageTranslationStore;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.Translator;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import xyz.xenondevs.invui.i18n.Languages;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@DreamAutoService(LangService.class)
public final class LangServiceImpl implements LangService, DreamService, Listener {

  private final @NotNull Map<String, MiniMessageTranslationStore> translationStore = new HashMap<>();
  private final Map<String, LangFile> langFiles = new HashMap<>();
  private final Set<Locale> invuiRegisteredLocales = new HashSet<>();

  private final @NotNull Map<UUID, Locale> playerLocales = new HashMap<>();
  private final Set<UUID> pendingInventoryUpdates = ConcurrentHashMap.newKeySet();
  private BukkitTask inventoryDebounceTask;

  private boolean enableItem = true, enableGUI = true;

  // ###############################################################
  // -------------------------- METHODS ----------------------------
  // ###############################################################

  @Override
  public void onLoad(@NotNull Plugin plugin) {
    load();
  }

  @Override
  public void onClose() {
    reset();
    if (this.inventoryDebounceTask != null) {
      this.inventoryDebounceTask.cancel();
      this.inventoryDebounceTask = null;
    }
    this.pendingInventoryUpdates.clear();
    this.playerLocales.clear();
  }

  // ###############################################################
  // ----------------------- STATIC METHODS ------------------------
  // ###############################################################

  @Override
  public void load() {
    if (!this.translationStore.isEmpty())
      reset();

    final var folder = new File(DreamAPI.getAPI().plugin().getDataFolder(), "lang");
    if (!folder.exists() || !folder.isDirectory()) return;


    try(final var paths = Files.walk(folder.toPath())) {
      paths.filter(Files::isRegularFile)
        .map(Path::toFile)
        .filter(this::isSupportedLangFile)
        .forEach(file -> load(file, false));
    } catch (IOException e) {
      throw new RuntimeException("Failed to load lang files in " + folder.getAbsolutePath(), e);
    }

    if (this.enableGUI)
      syncInvuiTranslations();

  }

  @Override
  public void load(@NotNull File file) {
    load(file, true);
  }

  private void load(@NotNull File file, boolean syncInvui) {
    final LangFile langFile;

    try {
      langFile = Configurations.MAPPER.readValue(file, LangFile.class);
    } catch (IOException exception) {
      throw new RuntimeException("Failed to read lang file " + file.getName(), exception);
    }

    if (langFile.namespace == null || langFile.namespace.isBlank())
      throw new IllegalArgumentException("Missing namespace for lang file " + file.getName());

    if (langFile.value == null || langFile.value.isBlank())
      throw new IllegalArgumentException("Missing value for lang file " + file.getName());

    final var langFolder = new File(DreamAPI.getAPI().plugin().getDataFolder(), "lang");
    final var fileKey = buildFileKey(langFolder, file);

    final var store = createTranslator(fileKey, langFile.namespace, langFile.value);

    if (langFile.defaultLocale != null && !langFile.defaultLocale.isBlank())
      store.defaultLocale(parseLocale(langFile.defaultLocale));

    if (langFile.keys != null) {
      for (final var entry : langFile.keys) {
        if (entry == null || entry.key == null || entry.key.isBlank() || entry.lang == null)
          continue;

        for (final var value : entry.lang) {
          if (value == null || value.locale == null || value.locale.isBlank() || value.value == null)
            continue;

          final var locale = parseLocale(value.locale);

          store.register(entry.key, locale, value.value);
        }
      }
    }

    this.langFiles.put(fileKey, langFile);

    if (syncInvui && this.enableGUI)
      syncInvuiTranslations();

  }

  @Override
  public Optional<Locale> getLocale(@NotNull UUID uuid) {
    return Optional.ofNullable(this.playerLocales.get(uuid));
  }

  @Override
  public Optional<String> getTranslation(final @NotNull Player player, final @NotNull String key) {
    return findTranslation(player.locale(), key);
  }

  @Override
  public Optional<String> getTranslation(final @NotNull Locale locale, final @NotNull String key) {
    return findTranslation(locale, key);
  }

  @Override
  public Optional<String> findTranslation(final @NotNull UUID uuid, final @NotNull String key) {
    return getLocale(uuid).flatMap(locale -> findTranslation(locale, key));
  }

  @Override
  public Optional<String> findTranslation(final @NotNull Locale locale, final @NotNull String key) {
    if (key.isBlank()) {
      return Optional.empty();
    }

    return this.langFiles.entrySet().stream()
      .sorted(Map.Entry.comparingByKey())
      .map(entry -> findTranslationInFile(entry.getValue(), locale, key))
      .flatMap(Optional::stream)
      .findFirst();
  }

  @Override
  public void enableItem(boolean value) {
    this.enableItem = value;
  }

  @Override
  public boolean isEnableItem() {
    return this.enableItem;
  }

  @Override
  public void enableGUI(boolean value) {
    this.enableGUI = value;
    Languages.getInstance().enableServerSideTranslations(value);

    if (value)
      syncInvuiTranslations();

  }

  @Override
  public boolean isEnableGUI() {
    return this.enableGUI;
  }

  @Override
  public Optional<Translator> getTranslator(@NotNull String value) {
    return Optional.ofNullable(this.translationStore.get(value));
  }

  @Override
  public MiniMessageTranslationStore createTranslator(@NotNull String label, @NotNull String namespace, @NotNull String value) {
    return this.translationStore.computeIfAbsent(label, v -> {
      final var store = MiniMessageTranslationStore.create(Key.key(namespace, value));
      GlobalTranslator.translator().addSource(store);
      return store;
    });
  }

  @Override
  public Map<String, LangFile> getLangFiles() {
    return Collections.unmodifiableMap(this.langFiles);
  }

  @Override
  public @NotNull Set<String> getLoadedFiles() {
    return Collections.unmodifiableSet(this.translationStore.keySet());
  }

  @Override
  public @NotNull Optional<LangFile> getLangFile(@NotNull String file) {
    return Optional.ofNullable(this.langFiles.get(file));
  }

  @Override
  public boolean unload(@NotNull String file) {
    final var store = this.translationStore.remove(file);
    this.langFiles.remove(file);

    if (store == null)
      return false;

    GlobalTranslator.translator().removeSource(store);

    if (this.enableGUI)
      syncInvuiTranslations();

    return true;
  }

  @Override
  public boolean reload(@NotNull String fileKey) {
    final var langFile = resolveLangFile(fileKey).orElse(null);
    if (langFile == null)
      return false;

    unload(fileKey);
    load(langFile);
    return true;
  }

  @Override
  public boolean add(@NotNull String fileKey) {
    final var langFile = resolveLangFile(fileKey).orElse(null);
    if (langFile == null)
      return false;

    this.load(langFile);
    return true;
  }

  @Override
  public void reset() {
    this.translationStore.values()
      .forEach(m -> GlobalTranslator.translator().removeSource(m));
    this.translationStore.clear();
    this.langFiles.clear();
    this.playerLocales.clear();

    if (this.enableGUI)
      syncInvuiTranslations();

  }

  @Override
  public boolean isSupportedLangFile(@NotNull File file) {
    return file.getName().toLowerCase(Locale.ROOT).endsWith(".json");
  }

  @Override
  public @NotNull String buildFileKey(@NotNull File langFolder, @NotNull File file) {
    final var relativePath = langFolder.toPath().relativize(file.toPath()).toString();
    final var withoutExtension = relativePath.replaceFirst("\\.[^.]+$", "");
    return withoutExtension.replace('\\', '_').replace('/', '_');
  }

  // ###############################################################
  // ----------------------- PRIVATE METHODS -----------------------
  // ###############################################################

  private @NotNull Optional<File> resolveLangFile(@NotNull String fileKey) {
    final var langFolder = new File(DreamAPI.getAPI().plugin().getDataFolder(), "lang");
    if (!langFolder.exists() || !langFolder.isDirectory()) {
      return Optional.empty();
    }

    try (final var paths = Files.walk(langFolder.toPath())) {
      return paths
        .filter(Files::isRegularFile)
        .map(Path::toFile)
        .filter(this::isSupportedLangFile)
        .filter(file -> buildFileKey(langFolder, file).equals(fileKey))
        .findFirst();
    } catch (IOException e) {
      throw new RuntimeException("Failed to resolve lang file for key " + fileKey, e);
    }
  }

  private @NotNull Optional<String> findTranslationInFile(final @NotNull LangFile file, final @NotNull Locale locale, final @NotNull String key) {
    if (file.keys == null)
      return Optional.empty();

    for (final var entry : file.keys) {
      if (entry == null || entry.key == null || entry.lang == null || !entry.key.equals(key)) {
        continue;
      }

      String languageFallback = null;

      for (final var value : entry.lang) {
        if (value == null || value.locale == null || value.locale.isBlank() || value.value == null) {
          continue;
        }

        final var translationLocale = parseLocale(value.locale);
        if (translationLocale.equals(locale)) {
          return Optional.of(value.value);
        }

        if (languageFallback == null && translationLocale.getLanguage().equals(locale.getLanguage())) {
          languageFallback = value.value;
        }
      }

      if (languageFallback != null)
        return Optional.of(languageFallback);

      if (file.defaultLocale == null || file.defaultLocale.isBlank()) {
        return Optional.empty();
      }

      final var defaultLocale = parseLocale(file.defaultLocale);
      for (final var value : entry.lang) {
        if (value == null || value.locale == null || value.locale.isBlank() || value.value == null) {
          continue;
        }

        if (parseLocale(value.locale).equals(defaultLocale)) {
          return Optional.of(value.value);
        }
      }

      return Optional.empty();
    }

    return Optional.empty();
  }

  private void syncInvuiTranslations() {
    final var mergedTranslations = new HashMap<Locale, Map<String, String>>();

    this.langFiles.entrySet().stream()
      .sorted(Map.Entry.comparingByKey())
      .forEach(entry -> mergeInvuiTranslations(entry.getValue(), mergedTranslations));

    final var localesToClear = new HashSet<Locale>(this.invuiRegisteredLocales);
    localesToClear.removeAll(mergedTranslations.keySet());

    localesToClear.forEach(locale -> {
      Languages.getInstance().addLanguage(locale, Collections.emptyMap());
      if (Locale.FRENCH.equals(locale)) {
        Languages.getInstance().addLanguage(Locale.FRANCE, Collections.emptyMap());
      }
    });

    mergedTranslations.forEach((locale, translations) -> {
      Languages.getInstance().addLanguage(locale, translations);
      if (Locale.FRENCH.equals(locale)) {
        Languages.getInstance().addLanguage(Locale.FRANCE, translations);
      }
    });

    this.invuiRegisteredLocales.clear();
    this.invuiRegisteredLocales.addAll(mergedTranslations.keySet());
  }

  private void mergeInvuiTranslations(@NotNull LangFile file, @NotNull Map<Locale, Map<String, String>> mergedTranslations) {
    if (file.keys == null)
      return;

    for (final var entry : file.keys) {
      if (entry == null || entry.key == null || entry.key.isBlank() || entry.lang == null) {
        continue;
      }

      for (final var value : entry.lang) {
        if (value == null || value.locale == null || value.locale.isBlank() || value.value == null) {
          continue;
        }

        final var locale = parseLocale(value.locale);
        mergedTranslations
          .computeIfAbsent(locale, ignored -> new HashMap<>())
          .putIfAbsent(entry.key, value.value);
      }
    }
  }

  private @NotNull String getBaseName(@NotNull String fileName) {
    final var index = fileName.lastIndexOf('.');
    return index == -1 ? fileName : fileName.substring(0, index);
  }

  private @NotNull Locale parseLocale(@NotNull String value) {
    return switch (value.toUpperCase(Locale.ROOT)) {
      case "US", "ENGLISH", "EN_US" -> Locale.US;
      case "UK", "EN_GB" -> Locale.UK;
      case "FRENCH", "FR", "FR_FR" -> Locale.FRENCH;
      case "GERMAN", "DE", "DE_DE" -> Locale.GERMAN;
      case "ITALIAN", "IT", "IT_IT" -> Locale.ITALIAN;
      case "JAPANESE", "JA", "JA_JP" -> Locale.JAPANESE;
      case "KOREAN", "KO", "KO_KR" -> Locale.KOREAN;
      case "CHINESE", "ZH", "ZH_CN" -> Locale.CHINESE;
      case "CANADA" -> Locale.CANADA;
      case "CANADA_FRENCH" -> Locale.CANADA_FRENCH;
      default -> {
        if (value.contains("_")) {
          final var split = value.split("_", 2);
          yield Locale.of(split[0].toLowerCase(Locale.ROOT), split[1].toUpperCase(Locale.ROOT));
        }
        if (value.contains("-")) {
          final var split = value.split("-", 2);
          yield Locale.of(split[0].toLowerCase(Locale.ROOT), split[1].toUpperCase(Locale.ROOT));
        }
        yield Locale.of(value.toLowerCase(Locale.ROOT));
      }
    };
  }

  private void debounceInventoryUpdate(final @NotNull Player player) {
    if (!this.enableItem)
      return;

    this.pendingInventoryUpdates.add(player.getUniqueId());

    if (this.inventoryDebounceTask == null || this.inventoryDebounceTask.isCancelled())
      this.inventoryDebounceTask = Bukkit.getScheduler().runTask(DreamAPI.getAPI().plugin(), this::flushPendingInventoryUpdates);
  }

  private void flushPendingInventoryUpdates() {
    this.inventoryDebounceTask = null;
    if (this.pendingInventoryUpdates.isEmpty())
      return;

    final var iterator = this.pendingInventoryUpdates.iterator();
    while (iterator.hasNext()) {
      final var uuid = iterator.next();
      iterator.remove();
      final var player = Bukkit.getPlayer(uuid);
      if (player != null && player.isOnline())
        updatePlayerInventory(player);
    }
  }

  private void updatePlayerInventory(final @NotNull Player player) {
    final var inv = player.getInventory();
    final var contents = inv.getContents();

    for (var i = 0; i < contents.length; i++) {
      final var item = contents[i];
      if (item == null || item.getType().isAir())
        continue;
      LangUtils.updateTranslate(player, item);
    }

    player.updateInventory();
  }

  private void updatePlayerHeldItems(@NotNull Player player) {
    final var inv = player.getInventory();

    final var mainHand = inv.getItemInMainHand();
    if (!mainHand.getType().isAir())
      LangUtils.updateTranslate(player, mainHand);

    final var offHand = inv.getItemInOffHand();
    if (!offHand.getType().isAir())
      LangUtils.updateTranslate(player, offHand);

    player.updateInventory();
  }

  // ###############################################################
  // ---------------------- LISTENER METHODS -----------------------
  // ###############################################################

  @EventHandler(priority = EventPriority.MONITOR)
  private void onLocaleChange(final @NotNull PlayerLocaleChangeEvent event) {
    final var player = event.getPlayer();
    final var newLocale = event.locale();
    final var previousLocale = this.playerLocales.put(player.getUniqueId(), newLocale);

    if (Objects.equals(previousLocale, newLocale))
      return;

    debounceInventoryUpdate(player);
    new LangUpdateEvent(player, newLocale).callEvent();
  }

  @EventHandler(priority = EventPriority.MONITOR)
  private void onQuit(final @NotNull PlayerQuitEvent event) {
    final var playerId = event.getPlayer().getUniqueId();
    this.playerLocales.remove(playerId);
    this.pendingInventoryUpdates.remove(playerId);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  private void onSlotChange(final @NotNull PlayerInventorySlotChangeEvent event) {
    final var player = event.getPlayer();
    final var oldItem = event.getOldItemStack();
    final var newItem = event.getNewItemStack();

    if (newItem.getType().isAir())
      return;

    if (oldItem.isSimilar(newItem) && oldItem.getAmount() == newItem.getAmount())
      return;

    debounceInventoryUpdate(player);
  }

  @EventHandler
  private void onJoin(final @NotNull PlayerJoinEvent event) {
    final var player = event.getPlayer();
    this.playerLocales.put(player.getUniqueId(), player.locale());
    debounceInventoryUpdate(player);
  }

}
