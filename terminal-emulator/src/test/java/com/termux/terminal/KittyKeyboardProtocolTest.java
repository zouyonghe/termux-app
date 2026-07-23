package com.termux.terminal;

public class KittyKeyboardProtocolTest extends TerminalTestCase {

    public void testQueryDefaultKeyboardMode() {
        withTerminalSized(10, 10).enterString("\033[?u");

        assertEquals("\033[?0u", mOutput.getOutputAndClear());
    }

    public void testSetKeyboardMode() {
        withTerminalSized(10, 10).enterString("\033[=9;1u");

        assertEquals(9, mTerminal.getKittyKeyboardFlags());
    }

    public void testSetKeyboardModeMasksUnsupportedFlags() {
        withTerminalSized(10, 10).enterString("\033[=255;1u");

        assertEquals(31, mTerminal.getKittyKeyboardFlags());
    }

    public void testKeyboardModePushAndPop() {
        withTerminalSized(10, 10)
            .enterString("\033[=1;1u")
            .enterString("\033[>9u")
            .enterString("\033[<u");

        assertEquals(1, mTerminal.getKittyKeyboardFlags());
    }

    public void testKeyboardModeStacksAreSeparatePerScreen() {
        withTerminalSized(10, 10)
            .enterString("\033[=1;1u")
            .enterString("\033[?1049h")
            .enterString("\033[=9;1u")
            .enterString("\033[?1049l");

        assertEquals(1, mTerminal.getKittyKeyboardFlags());
        enterString("\033[?1049h");
        assertEquals(9, mTerminal.getKittyKeyboardFlags());
    }
}
