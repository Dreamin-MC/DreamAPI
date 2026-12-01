package fr.dreamin.dreamapi.core.gui.service;

import fr.dreamin.dreamapi.api.gui.event.GuiWindowCloseEvent;
import fr.dreamin.dreamapi.api.gui.event.GuiWindowOpenEvent;
import fr.dreamin.dreamapi.api.gui.model.GuiInterface;
import fr.dreamin.dreamapi.api.gui.model.GuiSession;
import fr.dreamin.dreamapi.api.gui.service.GuiService;
import fr.dreamin.dreamapi.api.item.model.ItemAction;
import fr.dreamin.dreamapi.api.item.model.ItemContext;
import fr.dreamin.dreamapi.api.item.service.ItemRegistryService;
import fr.dreamin.dreamapi.api.services.DreamAutoService;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent.Reason;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Default runtime implementation of the GUI service with bounded history and thread-safe session tracking.
 */
@RequiredArgsConstructor
@DreamAutoService(GuiService.class)
public final class GuiServiceImpl implements GuiService, Listener {

  public static final int MAX_HISTORY_SIZE = 20;

  private final Map<UUID, GuiSession> currentSessions = new ConcurrentHashMap<>();
  private final Map<UUID, Deque<GuiSession>> history = new ConcurrentHashMap<>();

  @Override
  public void recordOpen(@NotNull Player player, @NotNull GuiInterface gui) {
    final var session = new GuiSession(
      player.getUniqueId(),
      player.getName(),
      String.valueOf(gui.name(player)),
      gui.getClass().getName(),
      gui
    );
    this.currentSessions.put(player.getUniqueId(), session);

    final var deque = this.history.computeIfAbsent(player.getUniqueId(), _ -> new ArrayDeque<>(MAX_HISTORY_SIZE));
    synchronized (deque) {
      deque.addFirst(session);
      while (deque.size() > MAX_HISTORY_SIZE)
        deque.removeLast();
    }
  }

  @Override
  public void recordClose(@NotNull Player player, @NotNull GuiInterface gui, @Nullable Reason reason) {
    final var session = this.currentSessions.remove(player.getUniqueId());
    if (session != null)
      session.close(reason);
  }

  @Override
  public @Nullable GuiSession getCurrentSession(@NotNull UUID playerId) {
    return this.currentSessions.get(playerId);
  }

  @Override
  public @NotNull List<GuiSession> getHistory(@NotNull UUID playerId) {
    final var deque = this.history.get(playerId);
    if (deque == null) return List.of();
    synchronized (deque) {
      return List.copyOf(deque);
    }
  }

  @Override
  public @Nullable GuiInterface getPreviousGui(@NotNull UUID playerId) {
    final var deque = this.history.get(playerId);
    if (deque == null) return null;
    synchronized (deque) {
      if (deque.size() < 2) return null;

      final var iterator = deque.iterator();
      iterator.next(); // current gui session
      return iterator.next().getGui();
    }
  }

  @Override
  public void clear(@NotNull UUID playerId) {
    this.currentSessions.remove(playerId);
    final var deque = this.history.remove(playerId);
    if (deque != null)
      synchronized (deque) {
        deque.clear();
      }
  }

  @EventHandler
  public void onPlayerQuit(final @NotNull PlayerQuitEvent event) {
    clear(event.getPlayer().getUniqueId());
  }

  @EventHandler
  private void onGuiOpen(final @NotNull GuiWindowOpenEvent event) {
    final var itemRegistry = Bukkit.getServicesManager().load(ItemRegistryService.class);
    if (itemRegistry == null) return;

    final var player = event.getPlayer();
    var item = player.getInventory().getItemInMainHand();
    if (item.getType().isAir()) item = player.getInventory().getItemInOffHand();
    if (item.getType().isAir()) return;

    final var registered = itemRegistry.get(item);
    if (registered == null) return;

    registered.execute(
      ItemAction.OPEN_GUI,
      new ItemContext(player, item, event)
    );
  }

  @EventHandler
  private void onGuiClose(final @NotNull GuiWindowCloseEvent event) {
    final var itemRegistry = Bukkit.getServicesManager().load(ItemRegistryService.class);
    if (itemRegistry == null) return;

    final var player = event.getPlayer();
    var item = player.getInventory().getItemInMainHand();
    if (item.getType().isAir()) item = player.getInventory().getItemInOffHand();
    if (item.getType().isAir()) return;

    final var registered = itemRegistry.get(item);
    if (registered == null) return;

    registered.execute(
      ItemAction.CLOSE_GUI,
      new ItemContext(player, item, event)
    );
  }

}
