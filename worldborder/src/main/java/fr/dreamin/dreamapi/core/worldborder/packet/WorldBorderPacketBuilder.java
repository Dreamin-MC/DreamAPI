package fr.dreamin.dreamapi.core.worldborder.packet;

import fr.dreamin.dreamapi.api.nms.packet.PacketConstants;
import fr.dreamin.dreamapi.api.worldborder.model.WorldBorderAction;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Constructor;

@UtilityClass
public final class WorldBorderPacketBuilder {

  private static boolean initialized = false;

  private static Class<?> worldBorderClass;
  private static Constructor<?> packetWorldBorderConstructor;
  private static Constructor<?> packetWorldBorderCenterConstructor;
  private static Constructor<?> packetWorldBorderSizeConstructor;
  private static Constructor<?> packetWorldBorderLerpConstructor;
  private static Constructor<?> packetWorldBorderWarningDelayConstructor;
  private static Constructor<?> packetWorldBorderWarningDistanceConstructor;

  public static synchronized void ensureInitialized() {
    if (initialized) return;

    try {
      worldBorderClass = Class.forName(PacketConstants.NMS_WORLD_BORDER);

      final var packetWorldBorderClass = Class.forName(PacketConstants.NMS_PACKET_WORLD_BORDER);
      final var packetWorldBorderCenterClass = Class.forName(PacketConstants.NMS_PACKET_WORLD_BORDER_CENTER);
      final var packetWorldBorderSizeClass = Class.forName(PacketConstants.NMS_PACKET_WORLD_BORDER_SIZE);
      final var packetWorldBorderWarningDelayClass = Class.forName(PacketConstants.NMS_PACKET_WORLD_BORDER_WARNING_DELAY);
      final var packetWorldBorderWarningDistanceClass = Class.forName(PacketConstants.NMS_PACKET_WORLD_BORDER_WARNING_DISTANCE);

      packetWorldBorderConstructor = getAccessibleConstructor(packetWorldBorderClass, worldBorderClass);
      packetWorldBorderCenterConstructor = getAccessibleConstructor(packetWorldBorderCenterClass, worldBorderClass);
      packetWorldBorderSizeConstructor = getAccessibleConstructor(packetWorldBorderSizeClass, worldBorderClass);
      packetWorldBorderWarningDelayConstructor = getAccessibleConstructor(packetWorldBorderWarningDelayClass, worldBorderClass);
      packetWorldBorderWarningDistanceConstructor = getAccessibleConstructor(packetWorldBorderWarningDistanceClass, worldBorderClass);

      try {
        final var packetWorldBorderLerpClass = Class.forName(PacketConstants.NMS_PACKET_WORLD_BORDER_LERP_SIZE);
        packetWorldBorderLerpConstructor = getAccessibleConstructor(packetWorldBorderLerpClass, worldBorderClass);
      } catch (ClassNotFoundException | NoSuchMethodException ignored) {
        packetWorldBorderLerpConstructor = null;
      }

      initialized = true;
    } catch (Exception e) {
      throw new RuntimeException("Failed to initialize WorldBorderPacketBuilder reflection", e);
    }
  }

  private static Constructor<?> getAccessibleConstructor(final Class<?> clazz, final Class<?>... paramTypes) throws NoSuchMethodException {
    final var constructor = clazz.getDeclaredConstructor(paramTypes);
    constructor.setAccessible(true);
    return constructor;
  }

  public static @NotNull Object createPacket(final @NotNull Object worldBorder, final @NotNull WorldBorderAction action)
    throws ReflectiveOperationException {
    ensureInitialized();
    return switch (action) {
      case INITIALIZE -> packetWorldBorderConstructor.newInstance(worldBorder);
      case LERP_SIZE -> (packetWorldBorderLerpConstructor == null
        ? packetWorldBorderSizeConstructor
        : packetWorldBorderLerpConstructor).newInstance(worldBorder);
      case SET_CENTER -> packetWorldBorderCenterConstructor.newInstance(worldBorder);
      case SET_SIZE -> packetWorldBorderSizeConstructor.newInstance(worldBorder);
      case SET_WARNING_BLOCKS -> packetWorldBorderWarningDistanceConstructor.newInstance(worldBorder);
      case SET_WARNING_TIME -> packetWorldBorderWarningDelayConstructor.newInstance(worldBorder);
    };
  }
}
