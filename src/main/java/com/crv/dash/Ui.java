package com.crv.dash;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Colors, sizes and view builders for the settings screens. There are no layout files: the app has no resource
 * pipeline beyond the launcher icon, and Android 4.2's own widgets look dated. Everything is drawn here.
 */
final class Ui {
    static final int BACKGROUND = 0xff000000;
    static final int CARD = 0xff0c1015;
    static final int CARD_EDGE = 0xff1b222b;
    static final int TEXT = 0xffeef2f6;
    static final int MUTED = 0xff93a1b0;
    static final int DIM = 0xff5d6b79;
    static final int ACCENT = 0xff81d4ff;
    static final int ON_ACCENT = 0xff04202e;
    static final int OK = 0xff8bd8a2;
    static final int OK_BACK = 0xff123a24;
    static final int WARN = 0xfff2c969;
    static final int WARN_BACK = 0xff44350f;
    static final int BAD = 0xffff8b80;
    static final int BAD_BACK = 0xff4a1616;
    static final int IDLE_BACK = 0xff151b22;

    private final Context context;
    final Typeface face;
    private final float density;

    Ui(Context context) {
        this.context = context;
        this.face = ClusterView.typeface(context);
        this.density = context.getResources().getDisplayMetrics().density;
    }

    int dp(float value) {
        return Math.round(value * density);
    }

    float widthDp() {
        return context.getResources().getDisplayMetrics().widthPixels / density;
    }

    TextView text(CharSequence value, float size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(face);
        view.setIncludeFontPadding(false);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    /** Sets the words only when they change. A TextView asks for a new layout on every call, even for the same words. */
    static void setTextIfChanged(TextView view, CharSequence words) {
        if (!view.getText().toString().contentEquals(words)) view.setText(words);
    }

    GradientDrawable surface(int fill, int edge, float radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radiusDp));
        if (edge != 0) shape.setStroke(Math.max(1, dp(1)), edge);
        return shape;
    }

    private StateListDrawable pressable(GradientDrawable normal, GradientDrawable pressed) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, pressed);
        states.addState(new int[] {}, normal);
        return states;
    }

    static LinearLayout.LayoutParams lp(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    LinearLayout.LayoutParams spaced(int width, int height, float leftDp, float topDp, float rightDp, float bottomDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(dp(leftDp), dp(topDp), dp(rightDp), dp(bottomDp));
        return params;
    }

    /** Takes all the width a row has left, after its other views. */
    LinearLayout.LayoutParams fill(float leftDp, float topDp, float rightDp, float bottomDp) {
        LinearLayout.LayoutParams params = spaced(0, ViewGroup.LayoutParams.WRAP_CONTENT, leftDp, topDp, rightDp, bottomDp);
        params.weight = 1;
        return params;
    }

    /** A rounded panel that holds a group of controls. */
    LinearLayout card() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundDrawable(surface(CARD, CARD_EDGE, 18));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        return card;
    }

    /** The small capitalized heading at the top of a card. */
    TextView label(String title) {
        TextView label = text(title.toUpperCase(java.util.Locale.US), 12, ACCENT);
        label.setPadding(0, 0, 0, dp(8));
        return label;
    }

    View divider() {
        View line = new View(context);
        line.setBackgroundColor(CARD_EDGE);
        line.setLayoutParams(spaced(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)), 0, 6, 0, 6));
        return line;
    }

    /** A large button, for a finger. The main one on a screen is filled, the others are quiet. */
    TextView button(String title, boolean main, View.OnClickListener onClick) {
        TextView button = text(title, 18, main ? ON_ACCENT : 0xffdfe7ee);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(52));
        button.setMinWidth(dp(140));
        button.setPadding(dp(22), 0, dp(22), 0);
        button.setBackgroundDrawable(main
                ? pressable(surface(ACCENT, 0, 14), surface(0xff5fb8e6, 0, 14))
                : pressable(surface(IDLE_BACK, 0xff2a333e, 14), surface(0xff1f2730, 0xff2a333e, 14)));
        button.setClickable(true);
        button.setOnClickListener(onClick);
        return button;
    }

    static void enable(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.4f);
    }

    ToggleRow toggle(String title, boolean checked) {
        return new ToggleRow(context, this, title, checked);
    }
}
