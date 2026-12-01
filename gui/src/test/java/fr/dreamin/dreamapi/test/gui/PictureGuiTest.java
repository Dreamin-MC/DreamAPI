package fr.dreamin.dreamapi.test.gui;

import fr.dreamin.dreamapi.api.gui.model.PictureGui;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PictureGui Pre-allocated Component & Font Constant Tests")
class PictureGuiTest {

  @Test
  void testStaticConstantsNotNull() {
    assertNotNull(PictureGui.FONT_KEY);
    assertEquals(Key.key("dreamin", "gui"), PictureGui.FONT_KEY);
    assertNotNull(PictureGui.DEFAULT);
    assertNotNull(PictureGui.GENERIC_9);
    assertNotNull(PictureGui.GENERIC_18);
    assertNotNull(PictureGui.GENERIC_27);
    assertNotNull(PictureGui.GENERIC_36);
    assertNotNull(PictureGui.GENERIC_45);
    assertNotNull(PictureGui.GENERIC_54);
    assertNotNull(PictureGui.MENU);
  }

  @Test
  void testMethodsReturnSameConstants() {
    assertSame(PictureGui.DEFAULT, PictureGui.DEFAULT());
    assertSame(PictureGui.GENERIC_9, PictureGui.GENERIC_9());
    assertSame(PictureGui.GENERIC_18, PictureGui.GENERIC_18());
    assertSame(PictureGui.GENERIC_27, PictureGui.GENERIC_27());
    assertSame(PictureGui.GENERIC_36, PictureGui.GENERIC_36());
    assertSame(PictureGui.GENERIC_45, PictureGui.GENERIC_45());
    assertSame(PictureGui.GENERIC_54, PictureGui.GENERIC_54());
    assertSame(PictureGui.MENU, PictureGui.MENU());
  }

  @Test
  void testOfRows() {
    assertSame(PictureGui.GENERIC_9, PictureGui.ofRows(1));
    assertSame(PictureGui.GENERIC_18, PictureGui.ofRows(2));
    assertSame(PictureGui.GENERIC_27, PictureGui.ofRows(3));
    assertSame(PictureGui.GENERIC_36, PictureGui.ofRows(4));
    assertSame(PictureGui.GENERIC_45, PictureGui.ofRows(5));
    assertSame(PictureGui.GENERIC_54, PictureGui.ofRows(6));
    assertSame(PictureGui.DEFAULT, PictureGui.ofRows(7));
  }
}
