package dev.vfyjxf.cloudlib.uitest.input;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The held-key seam: with a source installed, every modifier and clipboard chord CloudLib reads
 * through vanilla has to answer from that source instead of GLFW.
 */
class KeyStateSeamTest {

    private final IntSet held = new IntOpenHashSet();

    private final KeyState.Source source = held::contains;

    @AfterEach
    void clearTheSeam() {
        KeyState.clearSource(source);
    }

    @Test
    void modifiersComeFromTheInstalledSource() {
        KeyState.setSource(source);
        assertFalse(KeyState.isShiftDown());
        assertFalse(KeyState.isCtrlDown());
        assertFalse(KeyState.isAltDown());

        held.add(GLFW.GLFW_KEY_LEFT_SHIFT);
        assertTrue(KeyState.isShiftDown());
        assertFalse(KeyState.isCtrlDown());

        held.add(GLFW.GLFW_KEY_RIGHT_CONTROL);
        assertTrue(KeyState.isCtrlDown());
        assertTrue(KeyState.isShiftDown());

        held.add(GLFW.GLFW_KEY_LEFT_ALT);
        assertTrue(KeyState.isAltDown());
        assertTrue(KeyState.isCommandChord());
    }

    @Test
    void bothSpellingsOfAModifierCount() {
        KeyState.setSource(source);
        held.add(GLFW.GLFW_KEY_RIGHT_SHIFT);
        assertTrue(KeyState.isShiftDown());
        held.clear();
        held.add(GLFW.GLFW_KEY_LEFT_SHIFT);
        assertTrue(KeyState.isShiftDown());
        held.clear();

        held.add(GLFW.GLFW_KEY_LEFT_ALT);
        assertTrue(KeyState.isAltDown());
        held.clear();
        held.add(GLFW.GLFW_KEY_RIGHT_ALT);
        assertTrue(KeyState.isAltDown());
    }

    @Test
    void clipboardChordsNeedBothTheKeyAndTheModifier() {
        KeyState.setSource(source);
        assertFalse(KeyState.isCopy(GLFW.GLFW_KEY_C));
        assertFalse(KeyState.isPaste(GLFW.GLFW_KEY_V));
        assertFalse(KeyState.isCut(GLFW.GLFW_KEY_X));
        assertFalse(KeyState.isSelectAll(GLFW.GLFW_KEY_A));

        held.add(GLFW.GLFW_KEY_LEFT_CONTROL);
        assertTrue(KeyState.isCopy(GLFW.GLFW_KEY_C));
        assertTrue(KeyState.isPaste(GLFW.GLFW_KEY_V));
        assertTrue(KeyState.isCut(GLFW.GLFW_KEY_X));
        assertTrue(KeyState.isSelectAll(GLFW.GLFW_KEY_A));
        assertFalse(KeyState.isCopy(GLFW.GLFW_KEY_D), "a chord needs the right key as well");
    }

    @Test
    void anotherOwnerCannotClearTheInstalledSource() {
        KeyState.Source other = keyCode -> false;
        KeyState.setSource(source);
        KeyState.clearSource(other);
        assertTrue(KeyState.isInstalled());
        KeyState.clearSource(source);
        assertFalse(KeyState.isInstalled());
    }

    @Test
    void modifierMasksMatchTheGlfwBitsScreenExpects() {
        assertEquals(Keys.shiftMask, Keys.modifierMaskOf(GLFW.GLFW_KEY_LEFT_SHIFT));
        assertEquals(Keys.shiftMask, Keys.modifierMaskOf(GLFW.GLFW_KEY_RIGHT_SHIFT));
        assertEquals(Keys.controlMask, Keys.modifierMaskOf(GLFW.GLFW_KEY_LEFT_CONTROL));
        assertEquals(Keys.controlMask, Keys.modifierMaskOf(GLFW.GLFW_KEY_RIGHT_CONTROL));
        assertEquals(Keys.altMask, Keys.modifierMaskOf(GLFW.GLFW_KEY_LEFT_ALT));
        assertEquals(Keys.superMask, Keys.modifierMaskOf(GLFW.GLFW_KEY_LEFT_SUPER));
        assertEquals(0, Keys.modifierMaskOf(GLFW.GLFW_KEY_A));
        assertTrue(Keys.isModifier(GLFW.GLFW_KEY_LEFT_SHIFT));
        assertFalse(Keys.isModifier(GLFW.GLFW_KEY_A));
    }

    @Test
    void printableCharactersExcludeControlCodes() {
        assertFalse(Keys.isPrintable('\n'));
        assertFalse(Keys.isPrintable(31));
        assertFalse(Keys.isPrintable(127));
        assertTrue(Keys.isPrintable(' '));
        assertTrue(Keys.isPrintable('A'));
        assertTrue(Keys.isPrintable(0x4E2D));
    }

    @Test
    void textKeysCoverTheTypeableRange() {
        assertTrue(Keys.isTextKey(GLFW.GLFW_KEY_SPACE));
        assertTrue(Keys.isTextKey(GLFW.GLFW_KEY_A));
        assertTrue(Keys.isTextKey(GLFW.GLFW_KEY_APOSTROPHE));
        assertTrue(Keys.isTextKey(GLFW.GLFW_KEY_KP_1));
        assertFalse(Keys.isTextKey(GLFW.GLFW_KEY_LEFT_SHIFT));
    }
}
