package com.crv.dash;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

final class EqualizerDialog {
    private static final int MAX_STEPS = CardSettings.EQ_MAX_STEPS;
    private final Activity activity;
    private final Ui ui;
    private final Runnable onChange;
    private final Band[] bands = new Band[CardSettings.EQ_FREQUENCIES.length];
    private EqualizerPreset preset;
    private int[] gains;
    private TextView picker;
    private Dialog dialog;
    private PopupMenu menu;

    /** Runs onChange after each saved change, so that it can be heard straight away. */
    EqualizerDialog(Activity activity, Ui ui, Runnable onChange) {
        this.activity = activity;
        this.ui = ui;
        this.onChange = onChange;
    }

    /** Call before the activity goes away. Android does not close its dialogs. */
    void close() {
        if (menu != null) menu.dismiss();
        menu = null;
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    void show() {
        if (dialog != null && dialog.isShowing()) return;
        preset = CardSettings.equalizerPreset(activity);
        gains = CardSettings.equalizerGains(activity, preset);

        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(activity);
        LinearLayout panel = ui.card();
        scroll.addView(panel);

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(ui.text("Custom EQ", 25, Ui.TEXT), ui.fill(0, 0, 0, 0));
        TextView done = button("Done", 16, tapped -> close());
        header.addView(done, Ui.lp(ui.dp(92), ui.dp(48)));
        panel.addView(header);

        LinearLayout presets = new LinearLayout(activity);
        presets.setGravity(Gravity.CENTER_VERTICAL);
        presets.addView(ui.text("Preset", 16, Ui.MUTED));
        picker = button("", 17, this::showPresets);
        picker.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        picker.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        presets.addView(picker, ui.spaced(ui.dp(204), ui.dp(48), 14, 0, 0, 0));
        panel.addView(presets, ui.spaced(-1, -2, 0, 6, 0, 12));
        panel.addView(ui.divider());

        HorizontalScrollView horizontal = new HorizontalScrollView(activity);
        horizontal.setFillViewport(true);
        LinearLayout columns = new LinearLayout(activity);
        horizontal.addView(columns);
        for (int i = 0; i < bands.length; i++) {
            bands[i] = new Band(i);
            columns.addView(bands[i].column, new LinearLayout.LayoutParams(ui.dp(58), -2, 1));
        }
        panel.addView(horizontal, ui.spaced(-1, -2, 0, 4, 0, 0));
        refresh();

        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.show();
        window.setLayout(ui.dp(Math.min(740, ui.widthDp() - 24)), -2);
    }

    private void showPresets(View anchor) {
        if (menu != null) menu.dismiss();
        menu = new PopupMenu(activity, anchor);
        EqualizerPreset[] choices = EqualizerPreset.values();
        for (EqualizerPreset choice : choices) {
            menu.getMenu().add(0, choice.ordinal(), choice.ordinal(), choice.label)
                    .setCheckable(true).setChecked(choice == preset);
        }
        menu.setOnMenuItemClickListener(item -> {
            preset = choices[item.getItemId()];
            CardSettings.setEqualizerPreset(activity, preset);
            gains = CardSettings.equalizerGains(activity, preset);
            refresh();
            onChange.run();
            return true;
        });
        menu.show();
    }

    private void adjust(int band, int delta) {
        gains[band] = Math.max(-MAX_STEPS, Math.min(MAX_STEPS, gains[band] + delta));
        preset = EqualizerPreset.CUSTOM;
        CardSettings.setCustomEqualizerGains(activity, gains);
        refresh();
        onChange.run();
    }

    private void refresh() {
        Ui.setTextIfChanged(picker, preset.label + "  ▾");
        picker.setContentDescription("Preset, " + preset.label);
        for (int i = 0; i < bands.length; i++) bands[i].showGain(gains[i]);
    }

    private TextView button(String label, int size, View.OnClickListener click) {
        TextView button = ui.button(label, false, click);
        button.setMinWidth(0);
        button.setMinHeight(ui.dp(48));
        button.setPadding(0, 0, 0, 0);
        button.setTextSize(size);
        button.setFocusable(true);
        return button;
    }

    private final class Band {
        final LinearLayout column;
        private final TextView increase, decrease, value;
        private final GainMeter meter;

        Band(int index) {
            int hz = CardSettings.EQ_FREQUENCIES[index];
            String frequency = hz < 1000 ? hz + " Hz" : (hz / 1000) + " kHz";
            column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);

            increase = button("+", 24, tapped -> adjust(index, 1));
            decrease = button("−", 24, tapped -> adjust(index, -1));
            increase.setContentDescription("Increase " + frequency + " by 0.5 dB");
            decrease.setContentDescription("Decrease " + frequency + " by 0.5 dB");
            column.addView(increase, Ui.lp(ui.dp(50), ui.dp(48)));

            value = ui.text("", 15, Ui.TEXT);
            value.setGravity(Gravity.CENTER);
            column.addView(value, ui.spaced(-1, ui.dp(24), 0, 3, 0, 0));
            meter = new GainMeter();
            column.addView(meter, ui.spaced(ui.dp(42), ui.dp(90), 0, 0, 0, 6));
            column.addView(decrease, Ui.lp(ui.dp(50), ui.dp(48)));

            TextView label = ui.text(frequency, 14, Ui.MUTED);
            label.setGravity(Gravity.CENTER);
            column.addView(label, ui.spaced(-1, -2, 0, 7, 0, 0));
        }

        void showGain(int steps) {
            String db = steps == 0 ? "0.0 dB" : String.format(Locale.US, "%+.1f dB", steps * 0.5);
            Ui.setTextIfChanged(value, db);
            value.setTextColor(steps == 0 ? Ui.MUTED : Ui.TEXT);
            Ui.enable(increase, steps < MAX_STEPS);
            Ui.enable(decrease, steps > -MAX_STEPS);
            meter.steps = steps;
            meter.invalidate();
        }
    }

    private final class GainMeter extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();
        private int steps;

        GainMeter() {
            super(activity);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float midX = getWidth() / 2f;
            float midY = getHeight() / 2f;
            float halfWidth = ui.dp(6);
            float radius = ui.dp(3);
            track.set(midX - halfWidth, 0, midX + halfWidth, getHeight());
            paint.setColor(Ui.IDLE_BACK);
            canvas.drawRoundRect(track, radius, radius, paint);
            if (steps != 0) {
                float edge = midY - midY * steps / MAX_STEPS;
                track.set(midX - halfWidth, Math.min(midY, edge), midX + halfWidth, Math.max(midY, edge));
                paint.setColor(Ui.ACCENT);
                canvas.drawRoundRect(track, radius, radius, paint);
            }
            paint.setColor(Ui.DIM);
            paint.setStrokeWidth(ui.dp(1));
            canvas.drawLine(0, midY, getWidth(), midY, paint);
        }
    }
}
