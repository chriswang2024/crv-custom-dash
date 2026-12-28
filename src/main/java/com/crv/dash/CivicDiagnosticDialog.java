package com.crv.dash;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** The current step can be reopened from Settings while the capture is running. */
final class CivicDiagnosticDialog {
    interface Preview {
        String show();
    }

    static AlertDialog show(Context context, Ui ui, VehicleProfile vehicle, Preview preview, Runnable closePreview) {
        CivicDiagnostics session = CivicDiagnostics.get(context);
        Handler main = new Handler();
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(24), ui.dp(10), ui.dp(24), ui.dp(10));
        TextView instructions = ui.text("", 17, Ui.TEXT);
        TextView status = ui.text("", 14, Ui.MUTED);
        status.setPadding(0, ui.dp(12), 0, 0);
        TextView calibration = ui.button("Show calibration demo", false, v -> {
            String error = preview.show();
            Toast.makeText(context, error == null ? "Calibration demo on the instrument cluster" : error,
                    Toast.LENGTH_SHORT).show();
        });
        body.addView(instructions);
        body.addView(status);
        body.addView(calibration, ui.spaced(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        ScrollView scroll = new ScrollView(context);
        scroll.addView(body);

        AlertDialog dialog = new AlertDialog.Builder(context).setTitle("Diagnostic Tool").setView(scroll)
                .setNegativeButton("Close", null)
                .setNeutralButton("Skip", null)
                .setPositiveButton("Begin", null).create();
        dialog.show();
        TextView next = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        TextView skip = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);

        Runnable refresh = new Runnable() {
            private String lastTitle = "Diagnostic Tool";

            private void title(String value) {
                if (!value.equals(lastTitle)) {
                    lastTitle = value;
                    dialog.setTitle(value);
                }
            }

            @Override public void run() {
                if (!dialog.isShowing()) return;
                calibration.setVisibility(View.GONE);
                if (!session.begun()) {
                    title("Diagnostic Tool");
                    instructions.setText("Park before starting. Connect CarPlay and turn on Climate and volume "
                            + "bubbles if you want to verify them. Each check can be skipped or retried.");
                    status.setText("Dashi saves the report locally for you to share. You can reopen this tool during a check.");
                    next.setText("Begin");
                    skip.setVisibility(View.GONE);
                } else if (session.completed()) {
                    title("Diagnostic report ready");
                    instructions.setText(session.saved() ? "Send the report and any instrument cluster photo to the developer. "
                            + "The report is saved at\n" + CivicDiagnostics.file().getAbsolutePath()
                            : "Copy the report now. Dashi couldn’t save a file on this head unit.");
                    status.setText("");
                    next.setText("Copy report");
                    skip.setText("New report");
                    skip.setEnabled(true);
                    skip.setVisibility(View.VISIBLE);
                } else {
                    CivicDiagnostics.Step step = session.current();
                    title(session.stepNumber() + " of " + session.stepCount() + " · " + step.title);
                    if (session.awaitingReview()) {
                        instructions.setText(session.lastResult());
                        status.setText("Retry this check if you missed an action or want a clearer capture.");
                        next.setText(session.stepNumber() == session.stepCount() ? "Finish" : "Continue");
                        skip.setText("Retry");
                    } else {
                        Ui.setTextIfChanged(instructions, session.running() ? session.prompt() : step.instruction);
                        Ui.setTextIfChanged(status, session.running() ? "Recording · " + session.remaining() + " seconds left"
                                : "Tap Start before using the controls.");
                        Ui.setTextIfChanged(next, "Start");
                        Ui.setTextIfChanged(skip, "Skip");
                        if (!session.running() && step == CivicDiagnostics.Step.LIVE_CLUSTER)
                            calibration.setVisibility(View.VISIBLE);
                    }
                    skip.setVisibility(View.VISIBLE);
                    skip.setEnabled(!session.running());
                }
                next.setEnabled(!session.running());
                if (session.running()) main.postDelayed(this, 500);
            }
        };
        next.setOnClickListener(v -> {
            if (!session.begun()) session.begin(vehicle);
            else if (session.completed()) {
                ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("Dashi Civic diagnostics", session.report()));
                Toast.makeText(context, "Report copied", Toast.LENGTH_SHORT).show();
            } else {
                if (session.awaitingReview()) session.continueStep();
                else {
                    closePreview.run();
                    session.startStep();
                }
            }
            main.removeCallbacks(refresh);
            refresh.run();
        });
        skip.setOnClickListener(v -> {
            if (session.completed()) session.begin(vehicle);
            else if (session.awaitingReview()) {
                closePreview.run();
                session.startStep();
            } else session.skipStep();
            main.removeCallbacks(refresh);
            refresh.run();
        });
        dialog.setOnDismissListener(ignored -> {
            main.removeCallbacks(refresh);
            closePreview.run();
        });
        refresh.run();
        return dialog;
    }
}
