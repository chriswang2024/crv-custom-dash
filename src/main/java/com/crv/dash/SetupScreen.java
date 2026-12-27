package com.crv.dash;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The first-run setup check: a welcome page, the checks as they run, and the results. It rebuilds itself from
 * SetupCheck's state whenever that changes, so it does not matter how often the screen is closed and reopened.
 */
final class SetupScreen {
    interface Host {
        /** Leaves the setup check for the main screen. */
        void leave();

        /** Shows the demo on the instrument cluster. Returns what went wrong, or null. */
        String showDemo();
    }

    private final Context context;
    private final Ui ui;
    private final Host host;
    private final LinearLayout root;
    private final LinearLayout content;
    // The buttons stay on screen however long the page is.
    private final LinearLayout footer;
    private String shown = "";
    // A line next to the buttons, for what the last button did.
    private String note = "";
    private boolean started;

    SetupScreen(Context context, Ui ui, Host host) {
        this.context = context;
        this.ui = ui;
        this.host = host;
        root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BACKGROUND);
        ScrollView scroll = new ScrollView(context);
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(ui.dp(32), ui.dp(20), ui.dp(32), ui.dp(8));
        scroll.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(ui.dp(32), ui.dp(10), ui.dp(32), ui.dp(16));
        root.addView(footer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    View view() {
        return root;
    }

    /** Whether leaving now is safe. A check that is waiting for the root popup must not be interrupted. */
    boolean busy() {
        return SetupCheck.isRunning();
    }

    /** Called often while the screen is showing. Cheap when nothing changed. */
    void refresh() {
        String now = signature();
        if (now.equals(shown)) return;
        shown = now;
        content.removeAllViews();
        footer.removeAllViews();
        if (SetupCheck.isRunning()) buildRunning();
        else if (started && SetupCheck.hasResults()) buildResults();
        else buildWelcome();
    }

    /** Opens the results of a check that already finished, instead of the welcome page. */
    void showResults() {
        started = true;
        shown = "";
    }

    private String signature() {
        StringBuilder text = new StringBuilder();
        text.append(SetupCheck.isRunning()).append(started && SetupCheck.hasResults()).append(note);
        for (SetupCheck.Item item : SetupCheck.ITEMS) {
            text.append('|').append(item.state).append(item.result).append(item.detail);
        }
        return text.toString();
    }

    // ---- pages ----

    private void header(String step, String title, String sub) {
        content.addView(ui.text(step.toUpperCase(java.util.Locale.US), 13, Ui.ACCENT));
        TextView heading = ui.text(title, 30, Ui.TEXT);
        heading.setPadding(0, ui.dp(6), 0, ui.dp(4));
        content.addView(heading);
        content.addView(ui.text(sub, 17, Ui.MUTED));
    }

    private void buildWelcome() {
        header("Step 1 of 3 · Park the car first", "Let's check your setup", "It takes about 20 seconds and changes nothing.");
        LinearLayout steps = new LinearLayout(context);
        steps.setOrientation(LinearLayout.VERTICAL);
        steps.setPadding(0, ui.dp(22), 0, 0);
        step(steps, "1", "Turn the car on and connect your iPhone to CarPlay", null);
        step(steps, "2", "Press Start check below", "A popup from your root app may appear. Tap Allow.");
        step(steps, "3", "Read the results", null);
        content.addView(steps);

        LinearLayout actions = actions();
        actions.addView(ui.button("Start check", true, v -> {
            started = true;
            CardSettings.setSetupSeen(context);
            SetupCheck.start(context);
            refresh();
        }));
        actions.addView(ui.button("Skip for now", false, v -> {
            CardSettings.setSetupSeen(context);
            host.leave();
        }), ui.spaced(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 0, 0));
        addNote(actions, "Safe to repeat. Nothing is installed or changed.");
    }

    private void step(LinearLayout list, String number, String title, String small) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = ui.text(number, 18, Ui.ACCENT);
        badge.setGravity(Gravity.CENTER);
        badge.setBackgroundDrawable(ui.surface(0xff13222d, 0, 19));
        row.addView(badge, new LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)));
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.text(title, 20, Ui.TEXT));
        if (small != null) {
            TextView hint = ui.text(small, 15, Ui.MUTED);
            hint.setPadding(0, ui.dp(3), 0, 0);
            words.addView(hint);
        }
        row.addView(words, ui.fill(14, 0, 0, 0));
        list.addView(row, ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14));
    }

    private void buildRunning() {
        header("Step 2 of 3", "Checking…", "Please wait. This only takes a moment.");
        rows(false);
    }

    private void buildResults() {
        int problems = SetupCheck.problems();
        boolean good = problems == 0;
        int working = 0;
        for (SetupCheck.Item item : SetupCheck.ITEMS) if (item.state == SetupCheck.OK) working++;
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.VERTICAL);
        top.addView(ui.text("STEP 3 OF 3", 13, Ui.ACCENT));
        content.addView(top);
        LinearLayout summary = new LinearLayout(context);
        summary.setOrientation(LinearLayout.HORIZONTAL);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        StatusIcon badge = new StatusIcon(context, 50);
        badge.setState(good ? SetupCheck.OK : SetupCheck.WARN);
        summary.addView(badge);
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.text(good ? "All set" : problemTitle(problems), 28, Ui.TEXT));
        TextView sub = ui.text(good ? "Everything Dashi needs is working."
                : working > 0 ? "The rest is working. Fix these, then check again." : "Fix these, then check again.",
                16, Ui.MUTED);
        sub.setPadding(0, ui.dp(3), 0, 0);
        words.addView(sub);
        summary.addView(words, ui.fill(14, 0, 0, 0));
        content.addView(summary, ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 0));
        rows(good);

        if (good) {
            LinearLayout card = ui.card();
            card.setBackgroundDrawable(ui.surface(0xff0a141c, 0xff1f4259, 14));
            TextView tip = ui.text("Use the steering wheel buttons to select Navigation on the instrument cluster.", 17, 0xffc8d6e2);
            card.addView(tip);
            content.addView(card, ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        }
        LinearLayout actions = actions();
        if (good) {
            actions.addView(ui.button("Show demo on the instrument cluster", true, v -> {
                String problem = host.showDemo();
                note = problem == null ? "The demo shows for 20 seconds." : problem;
                refresh();
            }));
        } else {
            actions.addView(ui.button("Check again", true, v -> {
                note = "";
                SetupCheck.start(context);
                refresh();
            }));
            actions.addView(ui.button("Save report", false, v -> {
                String problem = SetupCheck.saveReport(context);
                note = problem == null ? "Saved to " + SetupCheck.REPORT.getPath() : problem;
                refresh();
            }), ui.spaced(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 0, 0));
        }
        actions.addView(ui.button("Done", false, v -> host.leave()),
                ui.spaced(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 0, 0));
        addNote(actions, note.isEmpty() && !good ? "Saves a text file for whoever is helping you." : note);
    }

    private static String problemTitle(int number) {
        if (number == 1) return "One thing needs a look";
        if (number == 2) return "Two things need a look";
        return number + " things need a look";
    }

    /** The five checks. A finished one that is fine shows only its answer, so that the page stays short. */
    private void rows(boolean compact) {
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        for (SetupCheck.Item item : SetupCheck.ITEMS) {
            int state = item.state;
            boolean fine = state == SetupCheck.OK;
            String detail;
            if (state == SetupCheck.PENDING) detail = item.purpose;
            else if (state == SetupCheck.RUNNING) detail = item.detail.isEmpty() ? "Checking…" : item.detail;
            else detail = fine ? "" : item.detail;
            list.addView(row(item, detail, compact && fine),
                    ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 5));
        }
        content.addView(list, ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
    }

    private View row(SetupCheck.Item item, String detail, boolean slim) {
        int state = item.state;
        int fill = Ui.CARD, edge = Ui.CARD_EDGE, answer = Ui.OK;
        if (state == SetupCheck.FAIL) { fill = 0xff1b0d0d; edge = 0xff5a2323; answer = Ui.BAD; }
        else if (state == SetupCheck.WARN) { fill = 0xff19140a; edge = 0xff54421a; answer = Ui.WARN; }
        else if (state == SetupCheck.RUNNING) { fill = 0xff0a141c; edge = 0xff2c5a78; answer = Ui.ACCENT; }
        else if (state == SetupCheck.PENDING || state == SetupCheck.SKIPPED) answer = Ui.DIM;

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(slim ? 40 : 48));
        row.setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(4));
        row.setBackgroundDrawable(ui.surface(fill, edge, 12));
        StatusIcon icon = new StatusIcon(context, 30);
        icon.setState(state);
        row.addView(icon);
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.text(item.name, 18, Ui.TEXT));
        if (!detail.isEmpty()) {
            TextView small = ui.text(detail, 14, state == SetupCheck.FAIL ? 0xfff0b3ad
                    : state == SetupCheck.WARN ? 0xffe8cf93 : Ui.MUTED);
            small.setPadding(0, ui.dp(2), 0, 0);
            words.addView(small);
        }
        row.addView(words, ui.fill(14, 0, 8, 0));
        String text = state == SetupCheck.RUNNING ? "Checking…" : state == SetupCheck.PENDING ? "Next" : item.result;
        TextView result = ui.text(text, 15, answer);
        result.setGravity(Gravity.RIGHT);
        row.addView(result);
        return row;
    }

    private LinearLayout actions() {
        return footer;
    }

    private void addNote(LinearLayout actions, String text) {
        TextView hint = ui.text(text, 13, Ui.MUTED);
        hint.setGravity(Gravity.RIGHT);
        actions.addView(hint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    }
}
