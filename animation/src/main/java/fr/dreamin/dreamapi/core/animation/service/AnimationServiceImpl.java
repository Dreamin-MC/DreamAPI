package fr.dreamin.dreamapi.core.animation.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticxo.modelengine.api.animation.property.IAnimationProperty;
import fr.dreamin.dreamapi.api.DreamAPI;
import fr.dreamin.dreamapi.api.animation.model.CameraKeyFrame;
import fr.dreamin.dreamapi.api.animation.model.KeyFrame;
import fr.dreamin.dreamapi.api.animation.service.AnimationService;
import fr.dreamin.dreamapi.api.annotations.Inject;
import fr.dreamin.dreamapi.api.config.Configurations;
import fr.dreamin.dreamapi.api.services.DreamAutoService;
import fr.dreamin.dreamapi.api.services.DreamService;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Inject
@DreamAutoService(AnimationService.class)
public final class AnimationServiceImpl implements DreamService, AnimationService, Listener {

  private final @Nullable Plugin plugin;

  private final @NotNull Map<IAnimationProperty, BukkitRunnable> runningRunnables = new ConcurrentHashMap<>();

	private final @NotNull Map<UUID, ItemStack[]> inventory = new ConcurrentHashMap<>();
	private final @NotNull Map<UUID, Location> lastLocation = new ConcurrentHashMap<>();
	private final @NotNull Map<UUID, Boolean> cancelMove = new ConcurrentHashMap<>();
	private final @NotNull Map<UUID, GameMode> lastGameMode = new ConcurrentHashMap<>();

  @Inject
  public AnimationServiceImpl(final @Nullable Plugin plugin) {
    this.plugin = plugin;
    if (plugin != null)
      try {
        Bukkit.getPluginManager().registerEvents(this, plugin);
      } catch (final Exception | LinkageError ignored) {}
  }

  public AnimationServiceImpl() {
    this(DreamAPI.isInitialized() ? DreamAPI.getAPI().plugin() : null);
  }

  @Override
  public void onClose() {
		final var runnables = new ArrayList<>(this.runningRunnables.values());
		this.runningRunnables.clear();

		for (final var runnable : runnables)
			runnable.cancel();

		this.cancelMove.clear();
		this.inventory.clear();
		this.lastLocation.clear();
		this.lastGameMode.clear();
  }

  @Override
  public @NotNull List<KeyFrame> deserializeKeyFrames(@NotNull String script) {
		if (script.isBlank())
			return List.of();

		try {
			final var root = Configurations.MAPPER.readTree(script);
			if (root == null || root.isNull())
				return List.of();

			if (root.isArray()) {
				final var keyFrames = new ArrayList<KeyFrame>();
				for (int i = 0; i < root.size(); i++) {
					try {
						final var node = root.get(i);
						keyFrames.add(deserializeKeyFrame(node));
					} catch (final Exception e) {
						logWarning("Failed to parse keyframe at index " + i + ": " + e.getMessage());
						throw e;
					}
				}
				return List.copyOf(keyFrames);
			}

			return List.of(deserializeKeyFrame(root));
		} catch (final Exception exception) {
			// Log the problematic JSON for debugging
			final var preview = script.substring(0, Math.min(200, script.length()));
			final var errorMsg = "Unable to parse animation keyframes\nJSON Preview: " + preview + (script.length() > 200 ? "..." : "");
			logWarning(errorMsg);
			throw new IllegalArgumentException(exception.getMessage(), exception);
		}
  }

  @Override
  public void applyKeyFrames(@NotNull IAnimationProperty property, @NotNull List<KeyFrame> keyFrames, @NotNull List<? extends Player> players) {
		for (final var keyFrame : keyFrames) {
			try {
				keyFrame.apply(property, players);

				if (keyFrame instanceof CameraKeyFrame cameraKeyFrame)
					applyCamFrame(cameraKeyFrame, players);

			} catch (final RuntimeException exception) {
				logWarning("Failed to apply animation keyframe " + keyFrame.getClass().getSimpleName() + ": " + exception.getMessage());
			}
		}
  }

  @Override
  public synchronized void registerRunnable(@NotNull IAnimationProperty property, @NotNull BukkitRunnable runnable) {
		final var previous = this.runningRunnables.get(property);
		if (previous != null && previous != runnable)
			previous.cancel();

		this.runningRunnables.put(property, runnable);
  }

  @Override
  public synchronized void unregisterRunnable(@NotNull IAnimationProperty property) {
		this.runningRunnables.remove(property);
  }

  @Override
  public synchronized BukkitRunnable getRunnable(@NotNull IAnimationProperty property) {
		return this.runningRunnables.get(property);
  }

	// ###############################################################
	// ----------------------- PRIVATE METHODS -----------------------
	// ###############################################################

  private @NotNull KeyFrame deserializeKeyFrame(@NotNull JsonNode node) {
		final var typeNode = node.get("type");
		if (typeNode == null || typeNode.isNull()) {
			throw new IllegalArgumentException("Animation keyframe is missing the 'type' property. JSON: " + node.toString());
		}

		final var typeName = typeNode.asText();
		try {
			// Jackson gerera automatiquement la polymorphie via @JsonTypeInfo
			return Configurations.MAPPER.treeToValue(node, KeyFrame.class);
		} catch (final Exception e) {
			final var msg = "Failed to deserialize keyframe of type '" + typeName + "'";
			logWarning(msg + ": " + e.getMessage());
			throw new IllegalArgumentException(msg + ": " + e.getMessage(), e);
		}
  }

	private void applyCamFrame(@NotNull CameraKeyFrame keyFrame, @NotNull List<? extends Player> players) {

		for (final var player : players) {
			final var uuid = player.getUniqueId();

			if (keyFrame.hasTags(CameraKeyFrame.CameraTag.CANCEL_MOVE))
				this.cancelMove.put(uuid, true);

			if (keyFrame.hasTags(CameraKeyFrame.CameraTag.RESTORE_MOVE))
				this.cancelMove.remove(uuid);

			if (keyFrame.hasTags(CameraKeyFrame.CameraTag.SAVE_LOCATION))
				this.lastLocation.put(uuid, player.getLocation());

			if (keyFrame.hasTags(CameraKeyFrame.CameraTag.RESTORE_LOCATION)) {
				final var location = this.lastLocation.get(uuid);
				if (location != null)
					player.teleport(location);
			}

			if (keyFrame.hasTags(CameraKeyFrame.CameraTag.SAVE_GAME_MODE))
				this.lastGameMode.put(uuid, player.getGameMode());

			if (keyFrame.hasTags(CameraKeyFrame.CameraTag.RESTORE_GAME_MODE)) {
				final var gameMode = this.lastGameMode.get(uuid);
				if (gameMode != null)
					player.setGameMode(gameMode);
			}

			if (keyFrame.hasTags(CameraKeyFrame.CameraTag.SAVE_INVENTORY))
				this.inventory.put(uuid, player.getInventory().getContents());

			if (keyFrame.hasTags(CameraKeyFrame.CameraTag.RESTORE_INVENTORY)) {
				final var content =  this.inventory.get(uuid);
				if (content != null)
					player.getInventory().setContents(content);
			}

		}

	}

	// ###############################################################
	// ---------------------- LISTENER METHODS -----------------------
	// ###############################################################

	@EventHandler
	private void onMove(final @NotNull PlayerMoveEvent event) {
		final var uuid = event.getPlayer().getUniqueId();

		if (Boolean.TRUE.equals(this.cancelMove.get(uuid)))
			if (event.hasChangedPosition())
				event.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	private void onPlayerQuit(final @NotNull PlayerQuitEvent event) {
		final var uuid = event.getPlayer().getUniqueId();
		this.cancelMove.remove(uuid);
		this.lastLocation.remove(uuid);
		this.lastGameMode.remove(uuid);
		this.inventory.remove(uuid);
	}

	private void logWarning(final @NotNull String message) {
		if (this.plugin != null)
			this.plugin.getLogger().warning(message);
		else if (DreamAPI.isInitialized())
			DreamAPI.getAPI().getLogger().warning(message);
	}

}
