package com.termux.app.wayland;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.PopupWindow;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.RequiresApi;

import com.termux.R;

@RequiresApi(26)
public final class WaylandPanel extends FrameLayout implements Bridge.Listener {
    private static final int PANEL = Color.rgb(29, 42, 45);
    private static final int FOREGROUND = Color.rgb(237, 247, 245);
    private static final int ACCENT = Color.rgb(164, 235, 203);
    private static final String DESKTOP_SCALE = "desktop_scale";
    private static final String TRACKPAD = "trackpad";

    private final SharedPreferences preferences;
    private final View session;
    private final LinearLayout notice;
    private final TextView message;
    private final Button reconnect;
    private final Runnable retry = this::connect;
    private DesktopView desktop;
    private Button ctrl;
    private Button alt;
    private PopupWindow scalePopup;
    private WaylandDisplay display;
    private Bridge connection;
    private int retries;
    private boolean receivedFrame;

    public WaylandPanel(Context context) {
        super(context);
        preferences = context.getSharedPreferences("wayland_display", Context.MODE_PRIVATE);
        session = createSession();
        addView(session, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        notice = new LinearLayout(context);
        notice.setOrientation(LinearLayout.VERTICAL);
        notice.setGravity(Gravity.CENTER_HORIZONTAL);
        notice.setPadding(dp(16), dp(12), dp(16), dp(12));
        notice.setBackground(panel(PANEL));
        message = label(0, 14, FOREGROUND);
        message.setGravity(Gravity.CENTER);
        message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        notice.addView(message);
        reconnect = new Button(context);
        reconnect.setText(R.string.wayland_reconnect);
        reconnect.setOnClickListener(v -> {
            retries = 0;
            connect();
        });
        notice.addView(reconnect);
        addView(notice, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    /** Updates the displayed compositor. Passing null releases the viewer but keeps the server running. */
    public void showDisplay(WaylandDisplay next) {
        if (next != display) {
            disconnect();
            display = next;
            retries = 0;
        }
        if (display == null) return;
        if (display.hasFailed()) {
            disconnect();
            showNotice(display.getFailure(), false);
        } else if (!display.isReady()) {
            showNotice(getResources().getString(R.string.wayland_starting), false);
        } else if (connection == null && retries == 0) {
            connect();
        }
    }

    private void connect() {
        if (display == null || connection != null) return;
        connection = display.connect(this);
        if (connection == null) return;
        showNotice(getResources().getString(R.string.wayland_connecting), false);
        desktop.connect(connection);
        connection.start();
    }

    private void disconnect() {
        removeCallbacks(retry);
        if (scalePopup != null) scalePopup.dismiss();
        if (connection != null) connection.close();
        connection = null;
        receivedFrame = false;
        desktop.connect(null);
        ctrl.setSelected(false);
        alt.setSelected(false);
    }

    private void showNotice(String text, boolean canReconnect) {
        message.setText(text);
        reconnect.setVisibility(canReconnect ? VISIBLE : GONE);
        notice.setVisibility(VISIBLE);
    }

    @Override
    public void onFrame(Bridge source, Bridge.Frame frame) {
        if (source != connection) return;
        desktop.showFrame(frame);
        if (!receivedFrame) {
            boolean firstConnection = retries == 0;
            receivedFrame = true;
            retries = 0;
            notice.setVisibility(GONE);
            if (firstConnection && hasWindowFocus()) desktop.requestFocus();
        }
    }

    @Override
    public void onCursor(Bridge source, Bridge.Cursor cursor) {
        if (source == connection) desktop.updateCursor(cursor);
    }

    @Override
    public void onOutputLimits(Bridge source, Bridge.OutputLimits limits) {
        if (source == connection) desktop.setOutputLimits(limits);
    }

    @Override
    public void onFailure(Bridge source) {
        if (source != connection) return;
        disconnect();
        if (display != null && display.isReady() && ++retries <= 3) {
            // The previous window's TCP connection may still be closing during a transfer.
            postDelayed(retry, 250);
        } else {
            showNotice(getResources().getString(R.string.wayland_connection_failed), true);
        }
    }

    public void resetInput() {
        desktop.resetInput();
        ctrl.setSelected(false);
        alt.setSelected(false);
    }

    private View createSession() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);

        desktop = new DesktopView(getContext());
        desktop.setDesktopScale(preferences.getInt(DESKTOP_SCALE, DesktopView.DEFAULT_SCALE));
        desktop.setTrackpad(preferences.getBoolean(TRACKPAD, true));
        layout.addView(desktop, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout keyBar = new LinearLayout(getContext());
        keyBar.setOrientation(LinearLayout.VERTICAL);
        keyBar.setBackgroundColor(PANEL);
        View divider = new View(getContext());
        divider.setBackgroundColor(0xff405154);
        keyBar.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));

        LinearLayout top = keyRow(keyBar);
        addKey(top, extraKey("ESC", Keyboard.ESCAPE));
        addKey(top, extraKey("/", Keyboard.SLASH));
        addKey(top, extraKey("-", Keyboard.MINUS));
        addKey(top, extraKey("HOME", Keyboard.HOME));
        addKey(top, extraKey("↑", Keyboard.UP));
        addKey(top, extraKey("END", Keyboard.END));
        addKey(top, extraKey("PGUP", Keyboard.PAGE_UP));
        Button keyboard = keyButton("⌨", view -> toggleKeyboard());
        keyboard.setContentDescription(getResources().getString(R.string.wayland_keyboard));
        addKey(top, keyboard);

        LinearLayout bottom = keyRow(keyBar);
        addKey(bottom, extraKey("TAB", Keyboard.TAB));
        ctrl = modifier("CTRL", Keyboard.CTRL);
        alt = modifier("ALT", Keyboard.ALT);
        addKey(bottom, ctrl);
        addKey(bottom, alt);
        addKey(bottom, extraKey("←", Keyboard.LEFT));
        addKey(bottom, extraKey("↓", Keyboard.DOWN));
        addKey(bottom, extraKey("→", Keyboard.RIGHT));
        addKey(bottom, extraKey("PGDN", Keyboard.PAGE_DOWN));
        Button options = keyButton("⋮", this::showSessionOptions);
        options.setContentDescription(getResources().getString(R.string.wayland_input_options));
        addKey(bottom, options);

        layout.addView(keyBar);
        return layout;
    }

    private LinearLayout keyRow(LinearLayout bar) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(row, new LinearLayout.LayoutParams(-1, dp(32)));
        return row;
    }

    private void addKey(LinearLayout row, Button key) {
        row.addView(key, new LinearLayout.LayoutParams(0, -1, 1));
    }

    private Button extraKey(String name, int key) {
        return keyButton(name, view -> {
            desktop.tapKey(key);
            desktop.requestFocus();
        });
    }

    private Button modifier(String name, int key) {
        return keyButton(name, view -> {
            boolean selected = !view.isSelected();
            view.setSelected(selected);
            desktop.sendKey(key, selected);
            desktop.requestFocus();
        });
    }

    private Button keyButton(String name, View.OnClickListener click) {
        Button key = new Button(getContext());
        key.setText(name);
        key.setAllCaps(false);
        key.setSingleLine(true);
        key.setLetterSpacing(0);
        key.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        key.setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1, TypedValue.COMPLEX_UNIT_SP);
        key.setMinWidth(0);
        key.setMinimumWidth(0);
        key.setMinHeight(0);
        key.setMinimumHeight(0);
        key.setPadding(0, 0, 0, 0);

        int[] selected = {android.R.attr.state_selected};
        key.setTextColor(new ColorStateList(new int[][] {selected, new int[0]},
                                            new int[] {ACCENT, FOREGROUND}));
        StateListDrawable background = new StateListDrawable();
        background.addState(selected, new ColorDrawable(0xff314b47));
        background.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
        key.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44a4ebcb), background,
                                             new ColorDrawable(Color.WHITE)));
        key.setBackgroundTintList(null);
        key.setOnClickListener(click);
        return key;
    }

    @SuppressWarnings("deprecation")
    public void toggleKeyboard() {
        if (!receivedFrame) return;
        desktop.requestFocus();
        InputMethodManager keyboard = getContext().getSystemService(InputMethodManager.class);
        if (Build.VERSION.SDK_INT < 30) {
            keyboard.toggleSoftInputFromWindow(desktop.getWindowToken(), InputMethodManager.SHOW_IMPLICIT, 0);
        } else if (desktop.getRootWindowInsets() != null &&
                   desktop.getRootWindowInsets().isVisible(WindowInsets.Type.ime())) {
            keyboard.hideSoftInputFromWindow(desktop.getWindowToken(), 0);
        } else {
            keyboard.showSoftInput(desktop, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void showSessionOptions(View anchor) {
        PopupMenu menu = new PopupMenu(getContext(), anchor);
        MenuItem inputMode = menu.getMenu().add(desktop.isTrackpad() ? R.string.wayland_direct_touch : R.string.wayland_trackpad);
        inputMode.setOnMenuItemClickListener(item -> {
            desktop.setTrackpad(!desktop.isTrackpad());
            preferences.edit().putBoolean(TRACKPAD, desktop.isTrackpad()).apply();
            desktop.requestFocus();
            return true;
        });
        menu.getMenu().add(R.string.wayland_desktop_scale).setOnMenuItemClickListener(item -> {
            anchor.post(this::showScalePopup);
            return true;
        });
        menu.show();
    }

    private void showScalePopup() {
        if (scalePopup != null || connection == null || session.getVisibility() != View.VISIBLE) {
            return;
        }

        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(8), dp(12), dp(8));
        content.setBackground(panel(0xb81d2a2d));

        int maximum = desktop.maxDesktopScale();
        int initial = Math.min(desktop.desktopScale(), maximum);
        TextView value = label(0, 14, FOREGROUND);
        value.setText(getResources().getString(R.string.wayland_desktop_scale_value, initial));
        content.addView(value);

        SeekBar slider = new SeekBar(getContext());
        slider.setContentDescription(getResources().getString(R.string.wayland_desktop_scale));
        slider.setMin(DesktopView.DEFAULT_SCALE);
        slider.setMax(maximum);
        slider.setProgress(initial);
        slider.setEnabled(maximum > DesktopView.DEFAULT_SCALE);
        content.addView(slider, new LinearLayout.LayoutParams(-1, dp(40)));

        scalePopup = new PopupWindow(content, Math.min(dp(320), Math.max(dp(1), session.getWidth() - dp(16))), -2, true);
        scalePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        scalePopup.setOutsideTouchable(true);
        scalePopup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        scalePopup.setElevation(dp(4));

        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar view, int percentage, boolean fromUser) {
                value.setText(getResources().getString(R.string.wayland_desktop_scale_value, percentage));
                if (fromUser) {
                    desktop.setDesktopScale(percentage);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar view) {}

            @Override
            public void onStopTrackingTouch(SeekBar view) {
                desktop.finishScaleChange();
            }
        });
        scalePopup.setOnDismissListener(() -> {
            scalePopup = null;
            desktop.finishScaleChange();
            preferences.edit().putInt(DESKTOP_SCALE, desktop.desktopScale()).apply();
        });
        int[] origin = new int[2];
        desktop.getLocationInWindow(origin);
        scalePopup.showAtLocation(session, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, origin[1] + dp(12));
    }

    private TextView label(int resource, int size, int color) {
        TextView label = new TextView(getContext());
        if (resource != 0) label.setText(resource);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private GradientDrawable panel(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(8));
        return shape;
    }

    private int dp(float value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }
}
