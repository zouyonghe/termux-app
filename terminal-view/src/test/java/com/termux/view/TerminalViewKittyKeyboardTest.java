package com.termux.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class TerminalViewKittyKeyboardTest {

    @Test
    public void inputCodePointOutputHonorsKittyKeyboardFlags() {
        TerminalEmulator emulator = new TerminalEmulator(new TerminalOutput() {
            @Override public void write(byte[] data, int offset, int count) {
            }

            @Override public void titleChanged(String oldTitle, String newTitle) {
            }

            @Override public void onCopyTextToClipboard(String text) {
            }

            @Override public void onPasteTextFromClipboard() {
            }

            @Override public void onBell() {
            }

            @Override public void onColorsChanged() {
            }
        }, 10, 10, 10, 10, 20, null);

        assertNull(TerminalView.getKittyCodeForInputCodePoint(emulator, 'a', false, false));

        feed(emulator, "\033[=1;1u");
        assertEquals("\033[99;5u", TerminalView.getKittyCodeForInputCodePoint(emulator, 'c', true, false));

        feed(emulator, "\033[=8;1u");
        assertEquals("\033[97;1u", TerminalView.getKittyCodeForInputCodePoint(emulator, 'a', false, false));

        feed(emulator, "\033[=24;1u");
        assertEquals("\033[97;1;97u", TerminalView.getKittyCodeForInputCodePoint(emulator, 'a', false, false));
    }

    private static void feed(TerminalEmulator emulator, String value) {
        byte[] bytes = value.getBytes();
        emulator.append(bytes, bytes.length);
    }
}
