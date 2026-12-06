package com.termux.app.wayland;

import android.view.KeyCharacterMap;
import android.view.KeyEvent;

final class Keyboard {
    static final int ESCAPE = 1;
    static final int BACKSPACE = 14;
    static final int TAB = 15;
    static final int ENTER = 28;
    static final int CTRL = 29;
    static final int ALT = 56;
    static final int UP = 103;
    static final int LEFT = 105;
    static final int RIGHT = 106;
    static final int DOWN = 108;

    static final int MINUS = 12;
    static final int SLASH = 53;
    static final int HOME = 102;
    static final int END = 107;
    static final int PAGE_UP = 104;
    static final int PAGE_DOWN = 109;

    private static final int[] LETTERS = {
        30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50,
        49, 24, 25, 16, 19, 31, 20, 22, 47, 17, 45, 21, 44
    };

    private static final String UNSHIFTED = "`1234567890-=[]\\;',./ ";
    private static final String SHIFTED = "~!@#$%^&*()_+{}|:\"<>? ";
    private static final int[] PUNCTUATION = {
        41, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
        26, 27, 43, 39, 40, 51, 52, 53, 57
    };

    private Keyboard() {}

    static int evdev(KeyEvent event) {
        if (event.getDeviceId() != KeyCharacterMap.VIRTUAL_KEYBOARD && event.getScanCode() > 0) {
            return event.getScanCode();
        }

        int key = event.getKeyCode();
        if (key >= KeyEvent.KEYCODE_A && key <= KeyEvent.KEYCODE_Z) {
            return LETTERS[key - KeyEvent.KEYCODE_A];
        }
        if (key >= KeyEvent.KEYCODE_1 && key <= KeyEvent.KEYCODE_9) {
            return key - KeyEvent.KEYCODE_1 + 2;
        }
        if (key >= KeyEvent.KEYCODE_F1 && key <= KeyEvent.KEYCODE_F10) {
            return key - KeyEvent.KEYCODE_F1 + 59;
        }
        switch (key) {
            case KeyEvent.KEYCODE_0: return 11;
            case KeyEvent.KEYCODE_ESCAPE: return ESCAPE;
            case KeyEvent.KEYCODE_DEL: return BACKSPACE;
            case KeyEvent.KEYCODE_FORWARD_DEL: return 111;
            case KeyEvent.KEYCODE_TAB: return TAB;
            case KeyEvent.KEYCODE_ENTER: return ENTER;
            case KeyEvent.KEYCODE_SPACE: return 57;
            case KeyEvent.KEYCODE_CTRL_LEFT: return CTRL;
            case KeyEvent.KEYCODE_CTRL_RIGHT: return 97;
            case KeyEvent.KEYCODE_ALT_LEFT: return ALT;
            case KeyEvent.KEYCODE_ALT_RIGHT: return 100;
            case KeyEvent.KEYCODE_SHIFT_LEFT: return 42;
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return 54;
            case KeyEvent.KEYCODE_META_LEFT: return 125;
            case KeyEvent.KEYCODE_META_RIGHT: return 126;
            case KeyEvent.KEYCODE_DPAD_UP: return UP;
            case KeyEvent.KEYCODE_DPAD_LEFT: return LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return RIGHT;
            case KeyEvent.KEYCODE_DPAD_DOWN: return DOWN;
            case KeyEvent.KEYCODE_MOVE_HOME: return HOME;
            case KeyEvent.KEYCODE_MOVE_END: return END;
            case KeyEvent.KEYCODE_PAGE_UP: return PAGE_UP;
            case KeyEvent.KEYCODE_PAGE_DOWN: return PAGE_DOWN;
            case KeyEvent.KEYCODE_F11: return 87;
            case KeyEvent.KEYCODE_F12: return 88;
            case KeyEvent.KEYCODE_GRAVE: return 41;
            case KeyEvent.KEYCODE_MINUS: return MINUS;
            case KeyEvent.KEYCODE_EQUALS: return 13;
            case KeyEvent.KEYCODE_LEFT_BRACKET: return 26;
            case KeyEvent.KEYCODE_RIGHT_BRACKET: return 27;
            case KeyEvent.KEYCODE_BACKSLASH: return 43;
            case KeyEvent.KEYCODE_SEMICOLON: return 39;
            case KeyEvent.KEYCODE_APOSTROPHE: return 40;
            case KeyEvent.KEYCODE_COMMA: return 51;
            case KeyEvent.KEYCODE_PERIOD: return 52;
            case KeyEvent.KEYCODE_SLASH: return SLASH;
            default: return 0;
        }
    }

    static int textKey(int codePoint) {
        if (codePoint >= 'a' && codePoint <= 'z') {
            return LETTERS[codePoint - 'a'];
        }
        if (codePoint >= 'A' && codePoint <= 'Z') {
            return -LETTERS[codePoint - 'A'];
        }
        if (codePoint == '\n' || codePoint == '\r') {
            return ENTER;
        }
        if (codePoint == '\t') {
            return TAB;
        }

        int index = UNSHIFTED.indexOf(codePoint);
        if (index >= 0) {
            return PUNCTUATION[index];
        }
        index = SHIFTED.indexOf(codePoint);
        return index >= 0 ? -PUNCTUATION[index] : 0;
    }
}
