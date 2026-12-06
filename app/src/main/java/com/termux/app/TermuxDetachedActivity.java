package com.termux.app;

/** A separate Android task hosting one tab from the same Termux service. */
public final class TermuxDetachedActivity extends TermuxActivity {
    static final String EXTRA_WINDOW_ID = "com.termux.extra.TAB_WINDOW_ID";

    @Override
    String getWindowId() {
        String id = getIntent().getStringExtra(EXTRA_WINDOW_ID);
        return id == null ? "" : id;
    }
}
