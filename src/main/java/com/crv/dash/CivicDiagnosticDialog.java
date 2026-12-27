package com.crv.dash;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** The current step can be reopened from Settings while the capture is running. */
final class CivicDiagnosticDialog {
    interface Preview {
        String show();
    }

    static AlertDialog show(Context context, Ui ui, VehicleProfile vehicle, Preview preview) {
        CivicDiagnostics session = CivicDiagnostics.get(context);
        Handler main = new Handler();
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(24), ui.dp(10), ui.dp(24), ui.dp(10));
        TextView instructions = ui.text("", 17, Ui.TEXT);
        TextView status = ui.text("", 14, Ui.MUTED);
        status.setPadding(0, ui.dp(12), 0, 0);
        body.addView(instructions);
        body.addView(status);

        AlertDialog dialog = new AlertDialog.Builder(context).setTitle("Diagnostic Tool").setView(body)
                .setNegativeButton("Close", null)
                .setNeutralButton("Skip", null)
                .setPositiveButton("Begin", null).create();
        dialog.show();
        TextView next = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        TextView skip = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);

        Runnable refresh = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                if (!session.begun()) {
                    dialog.setTitle("Diagnostic Tool");
                    instructions.setText("Park before starting. Dashi will guide you through instrument cluster, climate, "
                            + "and playback checks. Skip any control your car doesn’t have.");
                    status.setText("Dashi saves control readings and playback timing locally for you to share.");
                    next.setText("Begin");
                    skip.setVisibility(View.GONE);
                } else if (session.completed()) {
                    dialog.setTitle("Diagnostic report ready");
                    instructions.setText(session.saved() ? "Send the report and the instrument cluster photo to the developer. "
                            + "The report is saved at\n" + CivicDiagnostics.file().getAbsolutePath()
                            : "Copy the report now. Dashi couldn’t save a file on this head unit.");
                    status.setText(session.lastResult());
                    next.setText("Copy report");
                    skip.setText("New report");
                    skip.setEnabled(true);
                    skip.setVisibility(View.VISIBLE);
                } else {
                    CivicDiagnostics.Step step = session.current();
                    dialog.setTitle(session.stepNumber() + " of " + session.stepCount() + " · " + step.title);
                    instructions.setText(step.instruction);
                    String previous = session.lastResult() == null ? "" : session.lastResult() + "\n";
                    status.setText(session.running() ? "Recording · " + session.remaining() + " seconds left"
                            : previous + "Tap Start step first. Reopen Diagnostic Tool to continue.");
                    next.setText("Start step");
                    skip.setText("Skip");
                    skip.setVisibility(View.VISIBLE);
                    skip.setEnabled(!session.running());
                }
                next.setEnabled(!session.running());
                main.postDelayed(this, 500);
            }
        };
        next.setOnClickListener(v -> {
            if (!session.begun()) session.begin(vehicle);
            else if (session.completed()) {
                ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("Dashi Civic diagnostics", session.report()));
                Toast.makeText(context, "Report copied", Toast.LENGTH_SHORT).show();
            } else {
                session.startStep();
                if (session.current() == CivicDiagnostics.Step.INSTRUMENT_CLUSTER) {
                    String result = preview.show();
                    session.previewResult(result == null ? "shown" : result);
                }
            }
            main.removeCallbacks(refresh);
            refresh.run();
        });
        skip.setOnClickListener(v -> {
            if (session.completed()) session.begin(vehicle);
            else session.skipStep();
            main.removeCallbacks(refresh);
            refresh.run();
        });
        dialog.setOnDismissListener(ignored -> main.removeCallbacks(refresh));
        refresh.run();
        return dialog;
    }
}
