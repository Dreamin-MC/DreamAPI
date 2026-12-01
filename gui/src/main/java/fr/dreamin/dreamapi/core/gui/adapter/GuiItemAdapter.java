package fr.dreamin.dreamapi.core.gui.adapter;

import fr.dreamin.dreamapi.core.item.builder.ItemBuilder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Adapter converting DreamAPI {@link ItemBuilder} and {@link ItemStack} instances
 * into InvUI {@link xyz.xenondevs.invui.item.ItemBuilder} representations.
 * <p>
 * Decouples the {@code :item} module from any direct dependency on InvUI.
 * </p>
 */
public final class GuiItemAdapter {

  private GuiItemAdapter() {
    throw new UnsupportedOperationException("Utility class cannot be instantiated");
  }

  /**
   * Adapts a DreamAPI {@link ItemBuilder} into an InvUI ItemBuilder without intermediate cloning.
   *
   * @param builder the source ItemBuilder
   * @return the adapted InvUI ItemBuilder
   */
  public static xyz.xenondevs.invui.item.ItemBuilder toGuiItem(final @NotNull ItemBuilder builder) {
    return toGuiItem(builder.buildDirect());
  }

  /**
   * Adapts an {@link ItemStack} into an InvUI ItemBuilder, preserving display name, custom name, and lore.
   *
   * @param itemStack the source ItemStack
   * @return the adapted InvUI ItemBuilder
   */
  public static xyz.xenondevs.invui.item.ItemBuilder toGuiItem(final @NotNull ItemStack itemStack) {
    final var item = new xyz.xenondevs.invui.item.ItemBuilder(itemStack.clone());
    final var meta = itemStack.getItemMeta();
    if (meta == null) return item;

    final var name = meta.displayName() != null ? meta.displayName() : (meta.customName() != null ? meta.customName() : meta.itemName());

    if (meta instanceof SkullMeta skullMeta && skullMeta.customName() != null)
      item.setCustomName(Objects.requireNonNull(skullMeta.customName()));
    else if (name != null)
      item.setName(name);

    if (meta.lore() != null && meta.hasLore())
      item.setLore(Objects.requireNonNull(meta.lore()));

    return item;
  }
}
