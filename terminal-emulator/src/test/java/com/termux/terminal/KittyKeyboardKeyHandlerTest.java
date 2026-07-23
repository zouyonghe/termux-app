package com.termux.terminal;

import android.view.KeyEvent;

import junit.framework.TestCase;

public class KittyKeyboardKeyHandlerTest extends TestCase {

    public void testCtrlCDisambiguated() {
        assertEquals("\033[99;5u", KeyHandler.getKittyCode(KeyEvent.KEYCODE_C, KeyHandler.KEYMOD_CTRL, 'c', false, 1, false, false));
    }

    public void testShiftAWithAssociatedText() {
        assertEquals("\033[97;2;65u", KeyHandler.getKittyCode(KeyEvent.KEYCODE_A, KeyHandler.KEYMOD_SHIFT, 'A', false, 1, false, true));
    }

    public void testShiftAWithAlternateKey() {
        assertEquals("\033[97:65;2;65u", KeyHandler.getKittyCode(KeyEvent.KEYCODE_A, KeyHandler.KEYMOD_SHIFT, 'A', false, 1, true, true));
    }

    public void testNonAsciiAssociatedText() {
        assertEquals("\033[233;1;233u", KeyHandler.getKittyCode(KeyEvent.KEYCODE_UNKNOWN, 0, 'é', false, 1, false, true));
    }

    public void testArrowReleaseEvent() {
        assertEquals("\033[1;1:3A", KeyHandler.getKittyCode(KeyEvent.KEYCODE_DPAD_UP, 0, 0, true, 3, false, false));
    }

    public void testCodePointUsesKittyFlagsWithoutChangingNormalText() {
        assertNull(KeyHandler.getKittyCodeForCodePoint('a', 0, false, false, false, false, false));
        assertEquals("\033[99;5u", KeyHandler.getKittyCodeForCodePoint('c', KeyHandler.KEYMOD_CTRL, true, false, false, false, false));
        assertEquals("\033[97;1u", KeyHandler.getKittyCodeForCodePoint('a', 0, false, true, false, false, false));
        assertEquals("\033[97;1;97u", KeyHandler.getKittyCodeForCodePoint('a', 0, false, true, false, false, true));
    }
}
