package com.crv.dash;

/** Recognizes a fresh press of Honda's cluster Enter switch. */
final class EnterButton {
    private static final String EVENT = "StrgSwApService.sendNoPriorityStrgKeyEvent(";
    // StrgSwConst.STRG_KEY_ENTER is 4. Honda logs the same event again during priority routing.
    private static final String KEY = "KeyType = 4, sLastStrgSwKeyStatus = ";
    private boolean down;

    boolean pressed(String line) {
        if (!line.contains(EVENT)) return false;
        if (line.endsWith(KEY + '0')) down = false;
        if (down || !line.endsWith(KEY + '1')) return false;
        down = true;
        return true;
    }
}
