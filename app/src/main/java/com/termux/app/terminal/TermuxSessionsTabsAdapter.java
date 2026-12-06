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
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.app.TermuxTab;
import com.termux.shared.theme.NightMode;
import com.termux.shared.theme.ThemeUtils;
import com.termux.terminal.TerminalSession;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class TermuxSessionsTabsAdapter extends RecyclerView.Adapter<TermuxSessionsTabsAdapter.TabViewHolder> {

    private final TermuxActivity activity;
    private List<TabItem> items = Collections.emptyList();

    public TermuxSessionsTabsAdapter(TermuxActivity activity) {
        this.activity = activity;
    }

    public void setTabs(List<TermuxTab> tabs) {
        List<TabItem> previous = items;
        List<TabItem> next = new ArrayList<>(tabs.size());
        for (int i = 0; i < tabs.size(); i++) {
            TermuxTab tab = tabs.get(i);
            next.add(new TabItem(tab, i + 1, activity.getCurrentTab() == tab));
        }

        DiffUtil.DiffResult changes = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return previous.size();
            }

            @Override
            public int getNewListSize() {
                return next.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).tab == next.get(newPosition).tab;
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).hasSameContent(next.get(newPosition));
            }
        });
        items = next;
        changes.dispatchUpdatesTo(this);
    }

    @NonNull
    @Override
    public TabViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_tab_session, parent, false);
        TabViewHolder holder = new TabViewHolder(view);
        holder.itemView.setOnClickListener(v -> activity.selectTab(holder.tab));
        holder.menuButton.setOnClickListener(v -> {
            if (holder.tab != null) showMenu(v, holder.tab);
        });
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull TabViewHolder holder, int position) {
        TabItem item = items.get(position);
        holder.tab = item.tab;
        boolean darkTheme = ThemeUtils.shouldEnableDarkTheme(activity, NightMode.getAppNightMode().getName());

        if (item.selected) {
            holder.itemView.setBackgroundResource(darkTheme ? R.drawable.tab_active_background_dark : R.drawable.tab_active_background_light);
        } else {
            TypedValue background = new TypedValue();
            activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true);
            holder.itemView.setBackgroundResource(background.resourceId);
        }

        int color = darkTheme ? Color.WHITE : Color.BLACK;
        holder.titleView.setTextColor(item.failed ? Color.RED : color);
        int flags = holder.titleView.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG;
        holder.titleView.setPaintFlags(item.running ? flags : flags | Paint.STRIKE_THRU_TEXT_FLAG);

        if (item.headingLength == 0) {
            holder.titleView.setText(item.title);
        } else {
            SpannableString styledTitle = new SpannableString(item.title);
            styledTitle.setSpan(new StyleSpan(Typeface.BOLD), 0, item.headingLength, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (item.headingLength < item.title.length()) {
                styledTitle.setSpan(new StyleSpan(Typeface.ITALIC), item.headingLength, item.title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            holder.titleView.setText(styledTitle);
        }
    }

    @Override
    public void onViewRecycled(@NonNull TabViewHolder holder) {
        holder.tab = null;
        super.onViewRecycled(holder);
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
        return items.size();
    }

    private static final class TabItem {
        final TermuxTab tab;
        final boolean selected;
        final boolean running;
        final boolean failed;
        final String title;
        final int headingLength;

        TabItem(TermuxTab tab, int number, boolean selected) {
            this.tab = tab;
            this.selected = selected;
            TerminalSession terminal = tab.terminal;
            if (terminal == null) {
                failed = tab.display.hasFailed();
                running = !failed;
                title = tab.display.getTitle();
                headingLength = 0;
            } else {
                running = terminal.isRunning();
                failed = !running && terminal.getExitStatus() != 0;
                String name = TextUtils.isEmpty(terminal.mSessionName) ? "" : terminal.mSessionName;
                String heading = "[" + number + "] " + name;
                String terminalTitle = terminal.getTitle();
                title = TextUtils.isEmpty(terminalTitle) ? heading : heading + (name.isEmpty() ? "" : " ") + terminalTitle;
                headingLength = heading.length();
            }
        }

        boolean hasSameContent(TabItem other) {
            return selected == other.selected && running == other.running && failed == other.failed &&
                headingLength == other.headingLength && title.equals(other.title);
        }
    }

    static class TabViewHolder extends RecyclerView.ViewHolder {
        TermuxTab tab;
        final TextView titleView;
        final ImageButton menuButton;

        TabViewHolder(@NonNull View itemView) {
            super(itemView);
            titleView = itemView.findViewById(R.id.tab_title);
            menuButton = itemView.findViewById(R.id.tab_menu_button);
        }
    }
}
