package fr.dreamin.dreamapi.api.nms.packet;

import lombok.experimental.UtilityClass;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;

@UtilityClass
public final class PacketSender {

  /**
   * Send a single packet to a player.
   * Zero heap allocation path.
   */
  public static void send(final @NotNull Player player, final @Nullable Object packet) {
    if (packet == null) return;
    try {
      PacketReflection.sendPacket(player, packet);
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException("Failed to send packet to " + player.getName(), e);
    }
  }

  /**
   * Send multiple packets to a player.
   * Null packets are automatically filtered out.
   */
  public static void send(final @NotNull Player player, final @Nullable Object... packets) {
    if (packets == null || packets.length == 0) return;
    for (int i = 0; i < packets.length; i++) {
      final var packet = packets[i];
      if (packet == null) continue;
      try {
        PacketReflection.sendPacket(player, packet);
      } catch (ReflectiveOperationException e) {
        throw new RuntimeException("Failed to send packet to " + player.getName(), e);
      }
    }
  }

  /**
   * Send a collection of packets to a player.
   */
  public static void send(final @NotNull Player player, final @Nullable Iterable<?> packets) {
    if (packets == null) return;
    for (final var packet : packets) {
      if (packet == null) continue;
      try {
        PacketReflection.sendPacket(player, packet);
      } catch (ReflectiveOperationException e) {
        throw new RuntimeException("Failed to send packet to " + player.getName(), e);
      }
    }
  }

  /**
   * Send packet to multiple players.
   */
  public static void sendToAll(final @NotNull Object packet, final @NotNull Player... players) {
    if (packet == null || players == null || players.length == 0) return;
    for (int i = 0; i < players.length; i++) {
      final var player = players[i];
      if (player != null && player.isOnline()) send(player, packet);
    }
  }

  /**
   * Send packet to a collection of players.
   */
  public static void sendToAll(final @NotNull Object packet, final @NotNull Collection<? extends Player> players) {
    if (packet == null || players == null || players.isEmpty())
      return;
    for (final var player : players)
      if (player != null && player.isOnline())
        send(player, packet);
  }
}
