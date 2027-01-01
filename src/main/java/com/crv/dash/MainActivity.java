package com.crv.dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;


/** The settings screen, and the setup check that opens in its place the first time. */
public final class MainActivity extends Activity {
    private static final long PREVIEW_MS = 20_000;
    private static final long POLL_MS = 1000;
    // A screen at least this wide, in dp, gets two columns.
    private static final float TWO_COLUMNS_DP = 640;
    private static final int DEMO_DURATION_SECONDS = 222;
    private static final int DEMO_START_SECONDS = 48;
    private static final int DEMO_STEP_SECONDS = 4;
    private static MainActivity open;
    private final Handler main = new Handler();
    private final Runnable endPreview = () -> closePreview("Demo ended.");
    private HandlerThread readerThread;
    private Handler reader;
    private SongReader songs;
    private NavCard[] demoCards;
    private Ui ui;
    private ScrollView home;
    private SetupScreen setup;
    private boolean showingSetup;

    private ArtView art;
    private TextView songText;
    private TextView artistText;
    private TextView albumText;
    private ToggleRow cardRow;
    private ToggleRow feedbackRow;
    private ToggleRow rangeRow;
    private TextView rangeButton;
    private ToggleRow wirelessRow;
    private ToggleRow loudnessRow;
    private RadioGroup loudnessPresets;
    private ToggleRow equalizerRow;
    private TextView equalizerButton;
    private EqualizerDialog equalizerDialog;
    private ToggleRow autoRow;
    private ToggleRow logsRow;
    private TextView logsText, clearLogsButton;
    private StatusIcon setupIcon;
    private TextView setupText;
    private TextView demoButton;
    private TextView status;
    private TextView updateText;
    private TextView updateButton;
    private TextView channelButton;
    private final Runnable followSettings = new Runnable() {
        @Override public void run() {
            if (showingSetup) setup.refresh();
            else refreshSettings();
            main.postDelayed(this, showingSetup ? 250 : POLL_MS);
        }
    };
    private Presentation preview;
    private ClusterView panel;
    private SongReader.Song song;
    private boolean demoPreview;
    private long demoStartedAt;
    private Bitmap demoArtwork;
    private int readingSession;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        open = this;
        songs = new SongReader(this);
        readerThread = new HandlerThread("cluster-data");
        readerThread.start();
        reader = new Handler(readerThread.getLooper());
        // The background card runs on its own, so the car's ignition state can show it without this screen.
        if (CardSettings.needsService(this)) startService(new Intent(this, CardService.class));
        LogService.sync(this);

        ui = new Ui(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BACKGROUND));
        home = buildHome();
        setup = new SetupScreen(this, ui, setupHost());
        boolean updated = getIntent().getBooleanExtra("updated", false);
        // The first time, and while a check is still running, the setup check comes first. An update that has just
        // installed goes straight to its result instead.
        if (SetupCheck.isRunning() || (!CardSettings.setupSeen(this) && !updated)) {
            if (SetupCheck.isRunning()) setup.showResults();
            showSetup();
        } else {
            showHome();
        }
        updateData(null);
        // The install script opens the screen this way. The result is in the updates card.
        if (updated) main.postDelayed(() -> home.fullScroll(View.FOCUS_DOWN), 500);
    }

    // ---- screens ----

    private void showHome() {
        showingSetup = false;
        closePreview("");
        setContentView(home);
        refreshSettings();
    }

    private void showSetup() {
        showingSetup = true;
        closePreview("");
        setContentView(setup.view());
        setup.refresh();
    }

    private ScrollView buildHome() {
        boolean wide = ui.widthDp() >= TWO_COLUMNS_DP;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BACKGROUND);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(ui.dp(24), ui.dp(20), ui.dp(24), ui.dp(24));
        scroll.addView(page);

        // Title, with the version beside it.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(ui.text("Dashi", 28, Ui.TEXT));
        TextView subtitle = ui.text("Song and turn directions on the instrument cluster", 14, Ui.MUTED);
        subtitle.setPadding(0, ui.dp(4), 0, 0);
        titles.addView(subtitle);
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView version = ui.text("v" + Updater.installedName(this), 14, Ui.MUTED);
        version.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6));
        version.setBackgroundDrawable(ui.surface(Ui.IDLE_BACK, Ui.CARD_EDGE, 14));
        header.addView(version);
        page.addView(header, ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 16));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout right = wide ? new LinearLayout(this) : left;
        right.setOrientation(LinearLayout.VERTICAL);
        left.addView(nowPlayingCard(), cardParams());
        left.addView(clusterCard(), cardParams());
        left.addView(headUnitCard(), cardParams());
        right.addView(setupCard(), cardParams());
        right.addView(updatesCard(), cardParams());
        right.addView(diagnosticsCard(), cardParams());

        if (wide) {
            LinearLayout columns = new LinearLayout(this);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            columns.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            columns.addView(right, ui.fill(14, 0, 0, 0));
            page.addView(columns);
        } else {
            page.addView(left);
        }
        return scroll;
    }

    private LinearLayout.LayoutParams cardParams() {
        return ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 14);
    }

    private View nowPlayingCard() {
        LinearLayout card = ui.card();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        art = new ArtView(this, 76);
        card.addView(art);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        songText = ui.text("", 22, Ui.TEXT);
        songText.setSingleLine();
        songText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.addView(songText);
        artistText = ui.text("", 16, Ui.TEXT);
        artistText.setSingleLine();
        artistText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        artistText.setPadding(0, ui.dp(4), 0, 0);
        words.addView(artistText);
        albumText = ui.text("", 14, Ui.MUTED);
        albumText.setSingleLine();
        albumText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        albumText.setPadding(0, ui.dp(2), 0, 0);
        words.addView(albumText);
        card.addView(words, ui.fill(16, 0, 0, 0));
        return card;
    }

    private View headUnitCard() {
        LinearLayout card = ui.card();
        card.addView(ui.label("Head unit"));
        wirelessRow = ui.toggle("Wireless CarPlay", CardSettings.wireless(this));
        card.addView(wirelessRow.view);
        wirelessRow.setListener(checked -> {
            if (checked) WifiTest.password(this);
            CardSettings.setWireless(this, checked);
            settingsChanged();
        });
        card.addView(ui.divider());
        if (LoudnessControl.supported()) {
            loudnessRow = ui.toggle("Dynamic Loudness Compensation", CardSettings.loudness(this));
            loudnessRow.setListener(checked -> {
                CardSettings.setLoudness(this, checked);
                settingsChanged();
            });
            card.addView(loudnessRow.view);
            loudnessPresets = new RadioGroup(this);
            loudnessPresets.setOrientation(LinearLayout.HORIZONTAL);
            String[] strengths = {"Low", "Med", "High", "Extra High"};
            for (int i = 0; i < strengths.length; i++) {
                RadioButton choice = new RadioButton(this);
                choice.setId(LoudnessControl.LOW + i);
                choice.setText(strengths[i]);
                choice.setTextSize(16);
                choice.setTextColor(Ui.TEXT);
                choice.setMinHeight(ui.dp(48));
                loudnessPresets.addView(choice, new RadioGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            loudnessPresets.check(CardSettings.loudnessPreset(this));
            loudnessPresets.setOnCheckedChangeListener((group, preset) -> {
                if (preset != CardSettings.loudnessPreset(this)) {
                    CardSettings.setLoudnessPreset(this, preset);
                    settingsChanged();
                }
            });
            card.addView(loudnessPresets);
            card.addView(ui.divider());
            equalizerRow = ui.toggle("Custom EQ", CardSettings.equalizer(this));
            equalizerRow.setListener(checked -> {
                CardSettings.setEqualizer(this, checked);
                settingsChanged();
            });
            card.addView(equalizerRow.view);
            equalizerDialog = new EqualizerDialog(this, ui, this::settingsChanged);
            equalizerButton = ui.button("Adjust EQ bands", false, tapped -> equalizerDialog.show());
            card.addView(equalizerButton, ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 6));
            card.addView(ui.divider());
        }
        ToggleRow bubblesRow = ui.toggle("Climate and volume bubbles", CardSettings.bubbles(this));
        bubblesRow.setHint("Turn on to enable fan, temperature, and volume changes showing as small bubbles at the "
                + "bottom of the screen. This disables the factory bar that covers the top of CarPlay whenever a "
                + "volume change, temperature change, or fan speed change occurs.");
        card.addView(bubblesRow.view);
        bubblesRow.setListener(checked -> {
            CardSettings.setBubbles(this, checked);
            settingsChanged();
        });
        card.addView(ui.divider());
        ToggleRow jam = ui.toggle("Enlarge Spotify Jam QR code", CardSettings.jamQr(this));
        jam.setHint("Turn on to enable enlarging the Spotify Jam QR code while using CarPlay. While using Spotify "
                + "with CarPlay, if you are in the Spotify “Queue and Jam” screen, tapping the Jam QR code will "
                + "enlarge it, and tapping outside of the QR code dismisses the enlarged QR code.");
        jam.setListener(checked -> {
            CardSettings.setJamQr(this, checked);
            settingsChanged();
        });
        card.addView(jam.view);
        return card;
    }

    private static String wiredEffectsHint(boolean enabled, boolean wireless, String description) {
        if (!enabled) return description;
        if (wireless) return "Turn off Wireless CarPlay to use this with USB.";
        switch (LoudnessControl.status()) {
            case "ready": return description;
            case "unplug": return "Unplug the iPhone once to prepare the receiver.";
            case "busy": return "Restore the factory receiver in the loudness comparison panel first.";
            case "unsupported": return "The factory receiver build differs from the tested version.";
            case "error": return "Could not prepare the receiver. Check root access, then turn this off and on.";
            default: return "Preparing the wired CarPlay receiver.";
        }
    }

    private View clusterCard() {
        LinearLayout card = ui.card();
        card.addView(ui.label("Instrument cluster"));

        cardRow = ui.toggle("Show card at car start", CardSettings.isEnabled(this));
        cardRow.setHint("Turn on to enable Dashi automatically in the instrument cluster each time the car starts.");
        card.addView(cardRow.view);
        card.addView(ui.divider());
        feedbackRow = ui.toggle("Track and volume changes", CardSettings.feedback(this));
        card.addView(feedbackRow.view);
        card.addView(ui.divider());
        rangeRow = ui.toggle("Show vehicle range", CardSettings.showRange(this));
        rangeRow.setListener(checked -> {
            CardSettings.setShowRange(this, checked);
            settingsChanged();
        });
        card.addView(rangeRow.view);
        rangeButton = ui.button("", false, tapped -> confirmRangeReader());
        card.addView(rangeButton, ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 4));

        cardRow.setListener(checked -> {
            CardSettings.setEnabled(this, checked);
            settingsChanged();
        });
        feedbackRow.setListener(checked -> {
            CardSettings.setFeedback(this, checked);
            settingsChanged();
        });
        return card;
    }

    /** Asks before the range reader is installed or uninstalled. */
    private void confirmRangeReader() {
        boolean installed = RangeInstaller.isInstalled(this);
        new AlertDialog.Builder(this)
                .setTitle(installed ? "Uninstall range reader?" : "Install range reader?")
                .setMessage(installed
                        ? "This removes the range reader from the head unit and turns vehicle range off."
                        : "Honda only gives the range to system apps. To allow Dashi to read range, a small app will "
                        + "be installed on the system partition to read range. If you ever need to uninstall Dashi, "
                        + "uninstall the range reader in Dashi first.")
                .setPositiveButton(installed ? "Uninstall" : "Install", (dialog, which) -> {
                    if (installed) {
                        CardSettings.setShowRange(this, false);
                        settingsChanged();
                        RangeInstaller.uninstall(this);
                    } else {
                        RangeInstaller.install(this);
                    }
                    refreshSettings();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private View setupCard() {
        LinearLayout card = ui.card();
        card.addView(ui.label("Setup"));
        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.HORIZONTAL);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        setupIcon = new StatusIcon(this, 30);
        summary.addView(setupIcon);
        setupText = ui.text("", 18, Ui.TEXT);
        summary.addView(setupText, ui.fill(14, 0, 0, 0));
        card.addView(summary);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(ui.button("Check setup", true, v -> {
            // Show the pages from the start, since the point is to run the check.
            setup = new SetupScreen(this, ui, setupHost());
            showSetup();
        }));
        demoButton = ui.button("Show demo", false, v -> {
            if (preview == null) {
                String problem = showPreview(true);
                if (problem != null) setStatus(problem);
            } else {
                closePreview("Demo ended.");
            }
        });
        buttons.addView(demoButton, ui.spaced(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 0, 0));
        card.addView(buttons, ui.spaced(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));

        status = ui.text("", 14, Ui.MUTED);
        status.setPadding(0, ui.dp(10), 0, 0);
        status.setVisibility(View.GONE);
        card.addView(status);
        return card;
    }

    private SetupScreen.Host setupHost() {
        return new SetupScreen.Host() {
            @Override public void leave() {
                showHome();
            }

            @Override public String showDemo() {
                return showPreview(true);
            }
        };
    }

    private View updatesCard() {
        LinearLayout card = ui.card();
        card.addView(ui.label("Updates"));
        UpdateChannel channel = UpdateChannel.installed(Updater.installedName(this));
        UpdateChannel other = channel.other();
        card.addView(ui.text("Channel · " + channel.id, 14, Ui.MUTED));
        updateText = ui.text("", 17, Ui.TEXT);
        card.addView(updateText);
        updateButton = ui.button("Update now", true, v -> {
            Updater.start(this);
            refreshSettings();
        });
        card.addView(updateButton, ui.spaced(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 6));
        channelButton = ui.button("Switch to " + other.id, false, v -> new AlertDialog.Builder(this)
                .setTitle("Switch to " + other.id + "?")
                .setMessage(other == UpdateChannel.CIVIC_ALPHA
                        ? "Install the experimental Civic build. You can switch back to beta here."
                        : "Install the latest beta release. Your saved settings will carry over.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Switch", (dialog, which) -> {
                    if (!WifiTest.isRunning(this) && !StartupControl.wirelessBusy() && !RangeInstaller.isBusy()) {
                        Updater.switchTo(this, other);
                        refreshSettings();
                    }
                }).show());
        card.addView(channelButton, ui.spaced(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 6));
        card.addView(ui.divider());
        autoRow = ui.toggle("Update automatically", CardSettings.autoUpdate(this));
        autoRow.setHint("Turn on to allow Dashi to check for updates each time the car starts.");
        autoRow.setListener(checked -> {
            CardSettings.setAutoUpdate(this, checked);
            settingsChanged();
        });
        card.addView(autoRow.view);
        return card;
    }

    private View diagnosticsCard() {
        LinearLayout card = ui.card();
        card.addView(ui.label("Diagnostics"));
        logsRow = ui.toggle("Keep diagnostic logs", CardSettings.diagnostics(this));
        logsRow.setHint("Turn on to allow Dashi to keep " + LogRecorder.TOTAL_BYTES / 1048576
                + " MB of anonymous diagnostic logs in /sdcard/crv-dash/logs to help with Dashi development and bug reporting.");
        logsRow.setListener(checked -> {
            CardSettings.setDiagnostics(this, checked);
            LogService.sync(this);
            refreshSettings();
        });
        card.addView(logsRow.view);
        logsText = ui.text("", 14, Ui.MUTED);
        logsText.setPadding(0, ui.dp(6), 0, 0);
        card.addView(logsText);
        clearLogsButton = ui.button("Clear logs", false, v -> {
            LogService.clear();
            refreshSettings();
        });
        card.addView(clearLogsButton, ui.spaced(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        return card;
    }

    private void setStatus(String text) {
        status.setText(text);
        status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void settingsChanged() {
        // Send the final off transition too, so a running supervisor can release its resources.
        startService(new Intent(this, CardService.class));
        refreshSettings();
    }

    private void refreshSettings() {
        boolean rangeInstalled = RangeInstaller.isInstalled(this);
        boolean rangeBusy = RangeInstaller.isBusy();
        boolean showRange = rangeInstalled && CardSettings.showRange(this);
        rangeRow.setEnabled(rangeInstalled && !rangeBusy);
        rangeRow.setChecked(showRange);
        String rangeStatus = RangeInstaller.status();
        rangeRow.setHint((rangeInstalled ? "Show distance to empty on the instrument cluster, left of the outside temperature."
                : "Needs the range reader.") + (rangeStatus.isEmpty() ? "" : "\nStatus: " + rangeStatus));
        Ui.setTextIfChanged(rangeButton, rangeBusy ? "Please wait…"
                : rangeInstalled ? "Uninstall range reader" : "Install range reader");
        Ui.enable(rangeButton, !rangeBusy && !Updater.isBusy());
        if (panel != null && demoPreview) panel.setRange(showRange ? "95 mi" : null);
        boolean wireless = CardSettings.wireless(this);
        String state = StartupControl.wirelessState();
        boolean testing = WifiTest.isRunning(this);
        wirelessRow.setEnabled(wireless || (StartupControl.hasWireless() && !testing));
        String wirelessStatus;
        if (!StartupControl.hasWireless())
            wirelessStatus = "Wireless components not installed. CarPlay is USB only. See the README.";
        else if (testing) wirelessStatus = "Waiting for the Wi-Fi test to finish.";
        else if ("stopping".equals(state)) wirelessStatus = "Disabling Wireless CarPlay and restoring Wired CarPlay…";
        else if (!wireless) wirelessStatus = "CarPlay is USB only. To enable Wireless, turn the switch on.";
        else if ("connected".equals(state)) wirelessStatus = "Wireless CarPlay connected.";
        else if ("failed".equals(state))
            wirelessStatus = "Could not restore Wired CarPlay. Switch off and check the receiver.";
        else if ("wired".equals(state)) wirelessStatus = "Wireless CarPlay could not start. Wired CarPlay is available.";
        else wirelessStatus = "Enabling Wireless CarPlay…";
        wirelessRow.setHint("EXPERIMENTAL, WORKING BUT NOT 100% STABLE. Turn on to enable Wireless CarPlay. "
                + "The standalone hotspot disconnects Wi-Fi ADB. The wireless installer has an option to keep home Wi-Fi.\n"
                + "Status: " + wirelessStatus);

        if (loudnessRow != null) {
            boolean loudness = CardSettings.loudness(this);
            loudnessPresets.setVisibility(loudness ? View.VISIBLE : View.GONE);
            loudnessRow.setChecked(loudness);
            loudnessRow.setHint(wiredEffectsHint(loudness, wireless, "Adds bass to wired CarPlay at lower volumes."));
            boolean equalizer = CardSettings.equalizer(this);
            equalizerRow.setChecked(equalizer);
            equalizerRow.setHint(wiredEffectsHint(equalizer, wireless, "Eight adjustable bands for wired CarPlay."));
            equalizerButton.setVisibility(equalizer ? View.VISIBLE : View.GONE);
        }

        Ui.setTextIfChanged(updateText, Updater.status(this));
        Ui.setTextIfChanged(logsText, (CardSettings.diagnostics(this) ? "Status: Logging is on. "
                : "Status: Logging is off. ") + LogRecorder.summary());
        // Installing closes the app, which would interrupt these.
        boolean canUpdate = !Updater.isBusy() && !testing && !StartupControl.wirelessBusy() && !rangeBusy;
        Ui.enable(updateButton, canUpdate);
        Ui.enable(channelButton, canUpdate);

        boolean card = CardSettings.isEnabled(this);
        feedbackRow.setEnabled(card && StartupControl.hasFeedback());
        String feedbackStatus;
        if (!card) feedbackStatus = "Dashi is off. The factory overlays are handling volume changes and skips from the "
                + "steering wheel buttons.";
        else if (!StartupControl.hasFeedback() || !CardSettings.feedback(this))
            feedbackStatus = "The factory overlays are handling volume changes and skips from the steering wheel "
                    + "buttons. Select Navigation on the instrument cluster to see Dashi.";
        else if (StartupControl.feedbackActive())
            feedbackStatus = "Dashi is now handling volume changes and skips from the steering wheel buttons.";
        else feedbackStatus = "Dashi keeps trying when Navigation is selected. While parked, leave the buttons idle "
                + "for a few seconds.";
        feedbackRow.setHint("Turn on to suppress the factory volume and skip track overlay and show volume changes "
                + "and track skips on Dashi instead. On Navigation, Enter toggles play/pause.\nStatus: " + feedbackStatus);

        int found = CardSettings.setupResult(this);
        if (SetupCheck.isRunning()) {
            setupIcon.setState(SetupCheck.RUNNING);
            Ui.setTextIfChanged(setupText, "Checking…");
        } else if (SetupCheck.hasResults()) {
            int problems = SetupCheck.problems();
            setupIcon.setState(problems == 0 ? SetupCheck.OK : SetupCheck.WARN);
            Ui.setTextIfChanged(setupText, problems == 0 ? "All checks passed" : problems == 1 ? "One thing needs a look"
                    : problems + " things need a look");
        } else if (found != 0) {
            setupIcon.setState(found == 1 ? SetupCheck.OK : SetupCheck.WARN);
            Ui.setTextIfChanged(setupText, found == 1 ? "All checks passed" : "Needs attention");
        } else {
            setupIcon.setState(SetupCheck.PENDING);
            Ui.setTextIfChanged(setupText, "Not checked yet");
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        main.post(followSettings);
        songs.start();
        poll(++readingSession);
    }

    @Override
    protected void onStop() {
        ++readingSession;
        main.removeCallbacks(followSettings);
        reader.removeCallbacksAndMessages(null);
        closePreview("");
        songs.stop();
        updateData(null);
        super.onStop();
    }

    @Override
    protected void onPause() {
        // Never stay open in the background. At car off the head unit closes every open screen, and
        // force-stops the app of one that is slow to close. A force-stopped app gets no boot signal
        // and no service restart until someone taps its icon. CardService keeps running without this.
        // finish() belongs here: called from onStop, Android 4.2 leaves the screen half closed.
        // The exception is a setup check waiting for the root app's popup, which pauses this screen.
        if (!isChangingConfigurations() && !SetupCheck.isRunning()) finish();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (showingSetup && !setup.busy()) showHome();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (open == this) open = null;
        if (equalizerDialog != null) equalizerDialog.close();
        readerThread.quit();
        super.onDestroy();
    }

    /** Called at car off, a few seconds before the head unit starts closing open screens. */
    static void closeIfOpen() {
        if (open != null) open.finish();
    }

    private void poll(int session) {
        reader.post(() -> {
            SongReader.Song track = ScreenCovers.fill(songs.read());
            main.post(() -> {
                if (session == readingSession) {
                    updateData(track);
                    main.postDelayed(() -> {
                        if (session == readingSession) poll(session);
                    }, POLL_MS);
                }
            });
        });
    }

    /** Shows the preview on the instrument cluster. Returns what went wrong, or null. */
    private String showPreview(boolean demo) {
        DisplayManager displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        Display display = displays.getDisplay(1);
        if (display == null || !display.isValid()) return "The instrument cluster is unavailable.";

        Presentation candidate = new Presentation(this, display);
        candidate.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ClusterView content = new ClusterView(candidate.getContext());
        demoPreview = demo;
        if (demo) {
            demoStartedAt = SystemClock.elapsedRealtime();
            if (demoArtwork == null) demoArtwork = createDemoArtwork();
            if (demoCards == null) demoCards = DemoCards.create(this);
        }
        content.setData(demo ? demoSong() : song, demo ? demoNav() : null);
        if (demo) content.setRange(CardSettings.showRange(this) && RangeInstaller.isInstalled(this) ? "95 mi" : null);
        candidate.setContentView(content);
        Window window = candidate.getWindow();
        window.setType(WindowManager.LayoutParams.TYPE_SYSTEM_ERROR);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setFormat(PixelFormat.TRANSLUCENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        candidate.setOnDismissListener(dialog -> {
            if (preview == candidate) closePreview("The instrument cluster preview closed.");
        });

        try {
            candidate.show();
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException error) {
            candidate.dismiss();
            demoPreview = false;
            return "Android could not open the instrument cluster preview.";
        }

        preview = candidate;
        panel = content;
        demoButton.setText("Stop demo");
        setStatus("Showing sample directions and music on the instrument cluster for 20 seconds.");
        main.postDelayed(endPreview, PREVIEW_MS);
        return null;
    }

    private void closePreview(String message) {
        main.removeCallbacks(endPreview);
        Presentation showing = preview;
        preview = null;
        panel = null;
        demoPreview = false;
        if (showing != null) showing.dismiss();
        demoButton.setText("Show demo");
        setStatus(message);
    }

    private void updateData(SongReader.Song track) {
        song = track;
        Ui.setTextIfChanged(songText, track == null ? "Nothing playing" : track.title);
        songText.setTextColor(track == null ? Ui.MUTED : Ui.TEXT);
        Ui.setTextIfChanged(artistText, track == null ? "Play music over CarPlay." : track.artist == null ? "" : track.artist);
        artistText.setTextColor(track == null ? Ui.DIM : Ui.TEXT);
        artistText.setTextSize(track == null ? 14 : 16);
        Ui.setTextIfChanged(albumText, track == null || track.album == null ? "" : track.album);
        art.setArtwork(track == null ? null : track.artwork);
        if (panel != null) {
            panel.setData(demoPreview ? demoSong() : song, demoPreview ? demoNav() : null);
        }
    }

    private SongReader.Song demoSong() {
        int elapsed = (int) ((SystemClock.elapsedRealtime() - demoStartedAt) / 1000);
        int position = (DEMO_START_SECONDS + elapsed) % DEMO_DURATION_SECONDS;
        return new SongReader.Song("Midnight Boulevard", "The Paper Satellites",
                "After the Rain", demoArtwork, position, DEMO_DURATION_SECONDS);
    }

    private NavCard demoNav() {
        long elapsed = (SystemClock.elapsedRealtime() - demoStartedAt) / 1000;
        return demoCards[(int) (elapsed / DEMO_STEP_SECONDS % demoCards.length)];
    }

    private Bitmap createDemoArtwork() {
        Bitmap bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 0, 256, 256,
                Color.rgb(38, 69, 105), Color.rgb(224, 142, 104), Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, 256, 256, paint);
        paint.setShader(null);
        paint.setColor(Color.rgb(248, 201, 155));
        canvas.drawCircle(177, 84, 40, paint);
        paint.setColor(Color.rgb(30, 45, 72));
        canvas.drawRect(0, 169, 256, 256, paint);
        paint.setColor(Color.rgb(67, 83, 107));
        canvas.drawRect(0, 185, 256, 195, paint);
        paint.setColor(Color.rgb(164, 174, 173));
        canvas.drawRect(0, 213, 256, 216, paint);
        return bitmap;
    }
}
