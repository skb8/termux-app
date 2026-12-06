package com.termux.app.terminal;

import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.app.TermuxTab;
import com.termux.shared.theme.NightMode;
import com.termux.shared.theme.ThemeUtils;
import com.termux.terminal.TerminalSession;

import java.util.Collections;
import java.util.List;

public class TermuxSessionsTabsAdapter extends RecyclerView.Adapter<TermuxSessionsTabsAdapter.TabViewHolder> {

    private final TermuxActivity activity;
    private List<TermuxTab> tabs = Collections.emptyList();

    public TermuxSessionsTabsAdapter(TermuxActivity activity) {
        this.activity = activity;
    }

    public void setTabs(List<TermuxTab> tabs) {
        this.tabs = tabs;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public TabViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_tab_session, parent, false);
        return new TabViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TabViewHolder holder, int position) {
        TermuxTab tab = tabs.get(position);
        TerminalSession terminal = tab.terminal;
        boolean darkTheme = ThemeUtils.shouldEnableDarkTheme(activity, NightMode.getAppNightMode().getName());

        if (activity.getCurrentTab() == tab) {
            holder.itemView.setBackgroundResource(darkTheme ? R.drawable.tab_active_background_dark : R.drawable.tab_active_background_light);
        } else {
            TypedValue background = new TypedValue();
            activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true);
            holder.itemView.setBackgroundResource(background.resourceId);
        }

        boolean running = terminal == null ? !tab.display.hasFailed() : terminal.isRunning();
        boolean failed = terminal == null ? tab.display.hasFailed() : !running && terminal.getExitStatus() != 0;
        int color = darkTheme ? Color.WHITE : Color.BLACK;
        holder.titleView.setTextColor(failed ? Color.RED : color);
        int flags = holder.titleView.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG;
        holder.titleView.setPaintFlags(running ? flags : flags | Paint.STRIKE_THRU_TEXT_FLAG);

        if (terminal == null) {
            holder.titleView.setText(tab.display.getTitle());
        } else {
            String name = TextUtils.isEmpty(terminal.mSessionName) ? "" : terminal.mSessionName;
            String title = TextUtils.isEmpty(terminal.getTitle()) ? "" : terminal.getTitle();
            String heading = "[" + (position + 1) + "] " + name;
            String fullTitle = title.isEmpty() ? heading : heading + (name.isEmpty() ? "" : " ") + title;
            SpannableString styledTitle = new SpannableString(fullTitle);
            styledTitle.setSpan(new StyleSpan(Typeface.BOLD), 0, heading.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (heading.length() < fullTitle.length()) {
                styledTitle.setSpan(new StyleSpan(Typeface.ITALIC), heading.length(), fullTitle.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            holder.titleView.setText(styledTitle);
        }

        holder.itemView.setOnClickListener(v -> activity.selectTab(tab));
        holder.menuButton.setOnClickListener(v -> showMenu(v, tab));
    }

    private void showMenu(View anchor, TermuxTab tab) {
        PopupMenu menu = new PopupMenu(activity, anchor);
        if (tab.terminal != null) {
            menu.getMenu().add(R.string.tab_rename).setOnMenuItemClickListener(item -> {
                activity.getTermuxTerminalSessionClient().renameSession(tab.terminal);
                return true;
            });
        } else if (tab.display.isReady()) {
            menu.getMenu().add(R.string.wayland_open_terminal).setOnMenuItemClickListener(item -> {
                activity.openTerminalForDisplay(tab.display);
                return true;
            });
            menu.getMenu().add(R.string.wayland_copy_export).setOnMenuItemClickListener(item -> {
                activity.copyWaylandExport(tab.display);
                return true;
            });
        }

        int move = activity.isDetachedWindow() ? R.string.tab_return_main : R.string.tab_open_separate;
        menu.getMenu().add(move).setOnMenuItemClickListener(item -> {
            activity.moveTabToAnotherWindow(tab);
            return true;
        });
        menu.getMenu().add(R.string.tab_close).setOnMenuItemClickListener(item -> {
            activity.closeTab(tab);
            return true;
        });
        menu.show();
    }

    @Override
    public int getItemCount() {
        return tabs.size();
    }

    static class TabViewHolder extends RecyclerView.ViewHolder {
        final TextView titleView;
        final ImageButton menuButton;

        TabViewHolder(@NonNull View itemView) {
            super(itemView);
            titleView = itemView.findViewById(R.id.tab_title);
            menuButton = itemView.findViewById(R.id.tab_menu_button);
        }
    }
}
