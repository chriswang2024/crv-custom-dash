package com.crv.dash;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A setting: a title, an optional line of explanation under it and a switch. The whole row can be tapped. */
final class ToggleRow {
    interface Listener {
        void changed(boolean checked);
    }

    final LinearLayout view;
    final TextView hint;
    private final ToggleView toggle;
    private Listener listener;

    ToggleRow(Context context, Ui ui, String title, boolean checked) {
        view = new LinearLayout(context);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setMinimumHeight(ui.dp(56));
        view.setClickable(true);

        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.text(title, 18, Ui.TEXT));
        hint = ui.text("", 14, Ui.MUTED);
        hint.setVisibility(View.GONE);
        hint.setPadding(0, ui.dp(3), 0, 0);
        words.addView(hint);
        view.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        toggle = new ToggleView(context, checked);
        view.addView(toggle, ui.spaced(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                16, 0, 0, 0));
        view.setOnClickListener(tapped -> {
            toggle.setChecked(!toggle.isChecked(), true);
            if (listener != null) listener.changed(toggle.isChecked());
        });
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    void setHint(String text) {
        Ui.setTextIfChanged(hint, text);
        hint.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Shows a state without telling the listener. */
    void setChecked(boolean checked) {
        if (toggle.isChecked() != checked) toggle.setChecked(checked, false);
    }

    void setEnabled(boolean enabled) {
        Ui.enable(view, enabled);
    }
}
