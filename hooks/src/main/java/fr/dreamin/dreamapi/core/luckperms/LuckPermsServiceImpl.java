package fr.dreamin.dreamapi.core.luckperms;

import fr.dreamin.dreamapi.api.DreamAPI;
import fr.dreamin.dreamapi.api.dependency.RequiresDependency;
import fr.dreamin.dreamapi.api.luckperms.LuckPermsService;
import fr.dreamin.dreamapi.api.services.DreamAutoService;
import fr.dreamin.dreamapi.api.services.DreamService;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.node.Node;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Team;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@DreamAutoService(value = LuckPermsService.class)
@RequiresDependency("LuckPerms")
public final class LuckPermsServiceImpl implements LuckPermsService, DreamService, Listener {

  private static final Key RANK_FONT = Key.key("dreamin", "rank");
  private static final Key DEFAULT_FONT = Key.key("minecraft", "default");

  private final @NotNull Plugin plugin;

  private volatile LuckPerms luckPerms;

  private Component msgKickError = Component.text("Une erreur interne est survenue lors de la connexion. Veuillez réessayer plus tard.",
    NamedTextColor.RED);

  private boolean enabled;

  @NotNull
  private final Map<UUID, CachedMetaData> metaData = new ConcurrentHashMap<>();

  public LuckPermsServiceImpl(final @NotNull Plugin plugin) {
    this.plugin = plugin;
  }

  // ###############################################################
  // -------------------------- METHODS ----------------------------
  // ###############################################################

  @Override
  public boolean isEnabled() {
    return this.enabled;
  }

  @Override
  public void setEnabled(boolean enabled) {
    if (enabled == this.enabled) return;
    this.enabled = enabled;

    if (this.enabled) {
      Bukkit.getPluginManager().registerEvents(this, this.plugin);

      for (final var online : Bukkit.getOnlinePlayers()) {
        try {
          final var user = getLuckPerms().getUserManager().loadUser(online.getUniqueId()).get(3, TimeUnit.SECONDS);
          this.metaData.put(online.getUniqueId(), user.getCachedData().getMetaData());
          setPrefixSuffix(online);
          refreshPlayerVisuals(online);
        } catch (Exception e) {
          DreamAPI.getAPI().getLogger().warning("LuckPerms metadata load failed for " + online.getName());
        }
      }
    } else {
      HandlerList.unregisterAll(this);

      for (final var online : Bukkit.getOnlinePlayers()) {
        online.displayName(online.name());
        online.playerListName(online.name());
        removeScoreboardTeam(online);
      }
    }
  }

  @Override
  public Component getMsgKickError() {
    return this.msgKickError;
  }

  @Override
  public void setMsgKickError(Component msgKickError) {
    this.msgKickError = msgKickError;
  }

  @Override
  public CompletableFuture<String> getPrimaryGroup(@NotNull UUID uuid) {
    return getLuckPerms().getUserManager().loadUser(uuid)
      .thenApply(u -> u.getCachedData().getMetaData().getPrimaryGroup());
  }

  @Override
  public CompletableFuture<String> getPrefix(@NotNull UUID uuid) {
    return getLuckPerms().getUserManager().loadUser(uuid)
      .thenApply(u -> u.getCachedData().getMetaData().getPrefix());
  }

  @Override
  public CompletableFuture<String> getSuffix(@NotNull UUID uuid) {
    return getLuckPerms().getUserManager().loadUser(uuid)
      .thenApply(u -> u.getCachedData().getMetaData().getSuffix());
  }

  @Override
  public CompletableFuture<Void> setPermission(@NotNull UUID uuid, @NotNull String permission, boolean value) {
    return getLuckPerms().getUserManager().modifyUser(uuid, user -> user.data().add(Node.builder(permission).value(value).build()));
  }

  @Override
  public CompletableFuture<Void> removePermission(@NotNull UUID uuid, @NotNull String permission) {
    return getLuckPerms().getUserManager().modifyUser(uuid, user -> user.data().remove(Node.builder(permission).build()));
  }

  @Override
  public CompletableFuture<Void> applyTemporaryPermission(@NotNull UUID uuid, @NotNull String permission, boolean value, @NotNull Duration duration) {
    return getLuckPerms().getUserManager().modifyUser(uuid, user -> {
      user.data().add(Node.builder(permission)
        .expiry(duration)
        .value(value)
        .build());
    });
  }

  @Override
  public CompletableFuture<Void> schedulePermissionChange(@NotNull UUID uuid, @NotNull Runnable action, @NotNull Duration delay) {
    return CompletableFuture.runAsync(action, CompletableFuture.delayedExecutor(delay.toMillis(), TimeUnit.MILLISECONDS));
  }

  @Override
  public void refreshPlayerVisuals(@NotNull Player player) {
    getPrefix(player.getUniqueId()).thenCombine(getSuffix(player.getUniqueId()), (prefix, suffix) -> {
      updateScoreboardDisplay(player, prefix, suffix);
      return null;
    });
  }

  // ###############################################################
  // ----------------------- PRIVATE METHODS -----------------------
  // ###############################################################

  private @NotNull LuckPerms getLuckPerms() {
    var lp = this.luckPerms;
    if (lp == null) {
      synchronized (this) {
        lp = this.luckPerms;
        if (lp == null) {
          final var rsp = Bukkit.getServicesManager().getRegistration(LuckPerms.class);
          if (rsp == null)
            throw new IllegalStateException("LuckPerms provider not registered in ServicesManager");
          lp = rsp.getProvider();
          this.luckPerms = lp;
        }
      }
    }
    return lp;
  }

  private void updateScoreboardDisplay(final @NotNull Player player, final @Nullable String prefix, final @Nullable String suffix) {
    final var sb = Bukkit.getScoreboardManager().getMainScoreboard();
    final var teamName = "lp_" + player.getUniqueId().toString().replace("-", "").substring(0, 12);
    var team = sb.getTeam(teamName);
    if (team == null) {
      team = sb.registerNewTeam(teamName);
      team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.ALWAYS);
    }
    if (!team.hasEntity(player))
      team.addEntity(player);

    final var prefixComp = prefix != null && !prefix.isBlank()
      ? DreamAPI.LEGACY_COMPONENT_SERIALIZER.deserialize(prefix).font(RANK_FONT)
      : Component.empty();
    final var suffixComp = suffix != null && !suffix.isBlank()
      ? DreamAPI.LEGACY_COMPONENT_SERIALIZER.deserialize(suffix).font(RANK_FONT)
      : Component.empty();

    team.prefix(prefixComp.color(NamedTextColor.WHITE));
    team.suffix(suffixComp.color(NamedTextColor.WHITE));
    player.setScoreboard(sb);
  }

  private void removeScoreboardTeam(final @NotNull Player player) {
    final var sb = Bukkit.getScoreboardManager().getMainScoreboard();
    final var teamName = "lp_" + player.getUniqueId().toString().replace("-", "").substring(0, 12);
    final var team = sb.getTeam(teamName);
    if (team != null)
      team.unregister();
  }

  private void setPrefixSuffix(final Player player) {
    final var cachedMetaData = this.metaData.get(player.getUniqueId());

    if (cachedMetaData == null)
      return;

    final var prefix = cachedMetaData.getPrefix();
    final var suffix = cachedMetaData.getSuffix();

    var prefixComponent = (Component) Component.empty();
    var suffixComponent = (Component) Component.empty();
    if (prefix != null)
      prefixComponent = DreamAPI.LEGACY_COMPONENT_SERIALIZER
        .deserialize(prefix)
        .font(RANK_FONT).append(Component.space().font(DEFAULT_FONT));

    if (suffix != null)
      suffixComponent = DreamAPI.LEGACY_COMPONENT_SERIALIZER
        .deserialize(suffix)
        .font(RANK_FONT);

    final var playerName = player.name()
      .font(DEFAULT_FONT)
      .color(prefixComponent.color());

    final var displayName = prefixComponent.color(NamedTextColor.WHITE)
      .append(playerName)
      .append(suffixComponent.color(NamedTextColor.WHITE));

    player.displayName(displayName);
    player.playerListName(displayName);
  }

  // ###############################################################
  // ---------------------- LISTENER METHODS -----------------------
  // ###############################################################

  @EventHandler
  public void onPluginDisable(final @NotNull PluginDisableEvent event) {
    if ("LuckPerms".equals(event.getPlugin().getName())) {
      synchronized (this) {
        this.luckPerms = null;
        this.metaData.clear();
      }
      DreamAPI.getAPI().getLogger().info("[LuckPermsService] LuckPerms plugin disabled, provider cache cleared.");
    }
  }

  @EventHandler
  private void onQuit(final @NotNull PlayerQuitEvent event) {
    final var player = event.getPlayer();
    this.metaData.remove(player.getUniqueId());
    removeScoreboardTeam(player);
  }

  @EventHandler
  private void onLogin(final @NotNull AsyncPlayerPreLoginEvent event) {
    if (!this.enabled) return;

    final var uniqueId = event.getUniqueId();

    try {
      final var user = getLuckPerms().getUserManager().loadUser(uniqueId).get(5, TimeUnit.SECONDS);
      this.metaData.put(uniqueId, user.getCachedData().getMetaData());
    } catch (Exception e) {
      event.setLoginResult(AsyncPlayerPreLoginEvent.Result.KICK_OTHER);
      event.kickMessage(this.msgKickError);
    }
  }

  @EventHandler
  private void onJoin(final @NotNull PlayerJoinEvent event) {
    if (!this.enabled) return;

    final var player = event.getPlayer();
    setPrefixSuffix(player);
  }

  @EventHandler
  private void onChat(final @NotNull AsyncChatEvent event) {
    if (!this.enabled) return;

    event.renderer(ChatRenderer.viewerUnaware(new ChatRenderer.ViewerUnaware() {
      @Override
      public @NotNull Component render(@NotNull Player source, @NotNull Component sourceDisplayName, @NotNull Component message) {
        return sourceDisplayName.colorIfAbsent(NamedTextColor.WHITE)
          .append(Component.text(" » ", NamedTextColor.DARK_GRAY).font(DEFAULT_FONT))
          .append(message.colorIfAbsent(NamedTextColor.WHITE).font(DEFAULT_FONT));
      }
    }));
  }

}
