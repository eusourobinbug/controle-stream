package br.controle.stream;

import android.view.KeyEvent;

/** Converte as teclas do Android para os códigos de tecla do Windows (virtual-key). */
public final class Teclas {
    private Teclas() { }

    public static final int VK_SHIFT = 0xA0, VK_CTRL = 0xA2, VK_ALT = 0xA4, VK_WIN = 0x5B, VK_ESC = 0x1B,
            VK_TAB = 0x09, VK_ENTER = 0x0D, VK_BACKSPACE = 0x08, VK_ESQ = 0x25, VK_CIMA = 0x26, VK_DIR = 0x27, VK_BAIXO = 0x28;

    public static int vk(int k) {
        if (k >= KeyEvent.KEYCODE_A && k <= KeyEvent.KEYCODE_Z) return 0x41 + (k - KeyEvent.KEYCODE_A);
        if (k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) return 0x30 + (k - KeyEvent.KEYCODE_0);
        if (k >= KeyEvent.KEYCODE_F1 && k <= KeyEvent.KEYCODE_F12) return 0x70 + (k - KeyEvent.KEYCODE_F1);
        if (k >= KeyEvent.KEYCODE_NUMPAD_0 && k <= KeyEvent.KEYCODE_NUMPAD_9) return 0x60 + (k - KeyEvent.KEYCODE_NUMPAD_0);
        switch (k) {
            case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER: return VK_ENTER;
            case KeyEvent.KEYCODE_ESCAPE: return VK_ESC;
            case KeyEvent.KEYCODE_DEL: return VK_BACKSPACE;
            case KeyEvent.KEYCODE_FORWARD_DEL: return 0x2E;
            case KeyEvent.KEYCODE_TAB: return VK_TAB;
            case KeyEvent.KEYCODE_SPACE: return 0x20;
            case KeyEvent.KEYCODE_SHIFT_LEFT: return VK_SHIFT;
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return 0xA1;
            case KeyEvent.KEYCODE_CTRL_LEFT: return VK_CTRL;
            case KeyEvent.KEYCODE_CTRL_RIGHT: return 0xA3;
            case KeyEvent.KEYCODE_ALT_LEFT: return VK_ALT;
            case KeyEvent.KEYCODE_ALT_RIGHT: return 0xA5;
            case KeyEvent.KEYCODE_META_LEFT: return VK_WIN;
            case KeyEvent.KEYCODE_META_RIGHT: return 0x5C;
            case KeyEvent.KEYCODE_DPAD_UP: return VK_CIMA;
            case KeyEvent.KEYCODE_DPAD_DOWN: return VK_BAIXO;
            case KeyEvent.KEYCODE_DPAD_LEFT: return VK_ESQ;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return VK_DIR;
            case KeyEvent.KEYCODE_PAGE_UP: return 0x21;
            case KeyEvent.KEYCODE_PAGE_DOWN: return 0x22;
            case KeyEvent.KEYCODE_MOVE_HOME: return 0x24;
            case KeyEvent.KEYCODE_MOVE_END: return 0x23;
            case KeyEvent.KEYCODE_INSERT: return 0x2D;
            case KeyEvent.KEYCODE_CAPS_LOCK: return 0x14;
            case KeyEvent.KEYCODE_MINUS: return 0xBD;
            case KeyEvent.KEYCODE_EQUALS: return 0xBB;
            case KeyEvent.KEYCODE_LEFT_BRACKET: return 0xDB;
            case KeyEvent.KEYCODE_RIGHT_BRACKET: return 0xDD;
            case KeyEvent.KEYCODE_BACKSLASH: return 0xDC;
            case KeyEvent.KEYCODE_SEMICOLON: return 0xBA;
            case KeyEvent.KEYCODE_APOSTROPHE: return 0xDE;
            case KeyEvent.KEYCODE_GRAVE: return 0xC0;
            case KeyEvent.KEYCODE_COMMA: return 0xBC;
            case KeyEvent.KEYCODE_PERIOD: return 0xBE;
            case KeyEvent.KEYCODE_SLASH: return 0xBF;
            case KeyEvent.KEYCODE_NUMPAD_ADD: return 0x6B;
            case KeyEvent.KEYCODE_NUMPAD_SUBTRACT: return 0x6D;
            case KeyEvent.KEYCODE_NUMPAD_MULTIPLY: return 0x6A;
            case KeyEvent.KEYCODE_NUMPAD_DIVIDE: return 0x6F;
            case KeyEvent.KEYCODE_NUMPAD_DOT: return 0x6E;
            case KeyEvent.KEYCODE_SYSRQ: return 0x2C;
            case KeyEvent.KEYCODE_SCROLL_LOCK: return 0x91;
            case KeyEvent.KEYCODE_BREAK: return 0x13;
            case KeyEvent.KEYCODE_NUM_LOCK: return 0x90;
            default: return 0;
        }
    }
}
