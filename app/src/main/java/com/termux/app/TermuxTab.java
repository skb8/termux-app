package com.termux.app;

import com.termux.app.wayland.WaylandDisplay;
import com.termux.terminal.TerminalSession;

/** A service-owned session or display shown in one Termux activity. */
public final class TermuxTab {
    public final String id;
    public final TerminalSession terminal;
    public final WaylandDisplay display;
    String windowId = TermuxService.MAIN_WINDOW;
    boolean closeRequested;

    TermuxTab(TerminalSession terminal) {
        this.id = terminal.mHandle;
        this.terminal = terminal;
        this.display = null;
    }

    TermuxTab(WaylandDisplay display) {
        this.id = display.getId();
        this.terminal = null;
        this.display = display;
    }
}
