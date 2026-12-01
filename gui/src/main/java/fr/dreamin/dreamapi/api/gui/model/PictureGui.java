package fr.dreamin.dreamapi.api.gui.model;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.jetbrains.annotations.NotNull;

/**
 * Pre-instantiated immutable Adventure components and font keys for custom GUI textures.
 */
public final class PictureGui {

  public static final Key FONT_KEY = Key.key("dreamin", "gui");

  public static final Component DEFAULT = Component.text("七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七")
    .color(NamedTextColor.WHITE)
    .font(FONT_KEY);

  public static final Component GENERIC_9 = Component.text("七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七0")
    .color(NamedTextColor.WHITE)
    .font(FONT_KEY);

  public static final Component GENERIC_18 = Component.text("七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七1")
    .color(NamedTextColor.WHITE)
    .font(FONT_KEY);

  public static final Component GENERIC_27 = Component.text("七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七2")
    .color(NamedTextColor.WHITE)
    .font(FONT_KEY);

  public static final Component GENERIC_36 = Component.text("七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七3")
    .color(NamedTextColor.WHITE)
    .font(FONT_KEY);

  public static final Component GENERIC_45 = Component.text("七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七4")
    .color(NamedTextColor.WHITE)
    .font(FONT_KEY);

  public static final Component GENERIC_54 = Component.text("七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七5")
    .color(NamedTextColor.WHITE)
    .font(FONT_KEY);

  public static final Component MENU = Component.text("七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七七6")
    .color(NamedTextColor.WHITE)
    .font(FONT_KEY);

  private PictureGui() {
    throw new UnsupportedOperationException("Utility class cannot be instantiated");
  }

  public static @NotNull Component DEFAULT() {
    return DEFAULT;
  }

  public static @NotNull Component GENERIC_9() {
    return GENERIC_9;
  }

  public static @NotNull Component GENERIC_18() {
    return GENERIC_18;
  }

  public static @NotNull Component GENERIC_27() {
    return GENERIC_27;
  }

  public static @NotNull Component GENERIC_36() {
    return GENERIC_36;
  }

  public static @NotNull Component GENERIC_45() {
    return GENERIC_45;
  }

  public static @NotNull Component GENERIC_54() {
    return GENERIC_54;
  }

  public static @NotNull Component MENU() {
    return MENU;
  }

  public static @NotNull Component ofRows(int rows) {
    return switch (rows) {
      case 1 -> GENERIC_9;
      case 2 -> GENERIC_18;
      case 3 -> GENERIC_27;
      case 4 -> GENERIC_36;
      case 5 -> GENERIC_45;
      case 6 -> GENERIC_54;
      default -> DEFAULT;
    };
  }

}
