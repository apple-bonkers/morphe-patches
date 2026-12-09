package app.applepatches.extension.applemusic.automix;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import app.applepatches.extension.applemusic.appearance.MaterialYouAccent;

final class AutoMixUi {
    private AutoMixUi() {}

    private interface BooleanConsumer {
        void accept(boolean value);
    }

    static void open(final Activity activity) {
        if (activity == null || activity.isFinishing()) return;

        final Page page = new Page(activity, AutoMixStrings.text(activity, "dialog_title"));
        final LinearLayout content = page.createScrollBody();

        final boolean[] expandDisableCf = new boolean[]{false};
        final boolean[] expandAdvancedCf = new boolean[]{false};
        final boolean[] expandDisableAm = new boolean[]{false};

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            content.removeAllViews();

            // -----------------------------------------------------------------
            // Section 1: CROSSFADE
            // -----------------------------------------------------------------
            content.addView(page.sectionHeader(AutoMixStrings.text(activity, "section_crossfade")));
            LinearLayout cfCard = page.card();

            page.addSwitchRow(
                    cfCard,
                    AutoMixStrings.text(activity, "crossfade_enable"),
                    AutoMixStrings.text(activity, "crossfade_enable_summary"),
                    AutoMixPrefs.isCrossfadeEnabled(activity),
                    checked -> {
                        AutoMixPrefs.setCrossfadeEnabled(activity, checked);
                        rebuild[0].run();
                        if (AutoMixModelPolicy.shouldPromptOnCrossfadeEnabled(
                                checked,
                                AutoMixPrefs.isCrossfadeAutomatic(activity),
                                AutoMixModelDownloader.hasInstalledModel(activity))) {
                            showAutomaticCrossfadeModelPrompt(activity);
                        }
                    }
            );
            cfCard.addView(page.separator(), page.sepParams());

            boolean cfAuto = AutoMixPrefs.isCrossfadeAutomatic(activity);
            page.addSwitchRow(
                    cfCard,
                    AutoMixStrings.text(activity, "crossfade_automatic"),
                    AutoMixStrings.text(activity, "crossfade_automatic_summary"),
                    cfAuto,
                    checked -> {
                        AutoMixPrefs.setCrossfadeAutomatic(activity, checked);
                        rebuild[0].run();
                        if (AutoMixModelPolicy.shouldPromptOnAutomaticCrossfadeEnabled(
                                checked,
                                AutoMixModelDownloader.hasInstalledModel(activity))) {
                            showAutomaticCrossfadeModelPrompt(activity);
                        }
                    }
            );
            if (!cfAuto) {
                cfCard.addView(page.separator(), page.sepParams());

                int cfDuration = AutoMixPrefs.getCrossfadeDurationSec(activity);
                page.addSliderRow(
                        cfCard,
                        AutoMixStrings.text(activity, "crossfade_duration"),
                        AutoMixStrings.text(activity, "crossfade_duration_value", cfDuration),
                        1,
                        12,
                        1,
                        cfDuration,
                        value -> {
                            AutoMixPrefs.setCrossfadeDurationSec(activity, value);
                            return AutoMixStrings.text(activity, "crossfade_duration_value", value);
                        }
                );
            }
            cfCard.addView(page.separator(), page.sepParams());

            page.addSwitchRow(
                    cfCard,
                    AutoMixStrings.text(activity, "smooth_skip"),
                    AutoMixStrings.text(activity, "smooth_skip_summary"),
                    AutoMixPrefs.isSmoothSkipEnabled(activity),
                    checked -> AutoMixPrefs.setSmoothSkipEnabled(activity, checked)
            );
            cfCard.addView(page.separator(), page.sepParams());

            page.addExpandableRow(
                    cfCard,
                    AutoMixStrings.text(activity, "disable_crossfade_for"),
                    expandDisableCf[0],
                    () -> {
                        expandDisableCf[0] = !expandDisableCf[0];
                        rebuild[0].run();
                    }
            );
            if (expandDisableCf[0]) {
                cfCard.addView(page.separator(), page.sepParams());
                page.addSwitchRow(
                        cfCard,
                        AutoMixStrings.text(activity, "disable_same_album"),
                        null,
                        AutoMixPrefs.isDisableCrossfadeSameAlbum(activity),
                        checked -> AutoMixPrefs.setDisableCrossfadeSameAlbum(activity, checked)
                );
                cfCard.addView(page.separator(), page.sepParams());
                page.addSwitchRow(
                        cfCard,
                        AutoMixStrings.text(activity, "disable_short_tracks"),
                        null,
                        AutoMixPrefs.isDisableCrossfadeShortTracks(activity),
                        checked -> AutoMixPrefs.setDisableCrossfadeShortTracks(activity, checked)
                );
                cfCard.addView(page.separator(), page.sepParams());
                page.addSwitchRow(
                        cfCard,
                        AutoMixStrings.text(activity, "disable_spoken_word"),
                        null,
                        AutoMixPrefs.isDisableCrossfadeSpoken(activity),
                        checked -> AutoMixPrefs.setDisableCrossfadeSpoken(activity, checked)
                );
            }

            cfCard.addView(page.separator(), page.sepParams());
            page.addExpandableRow(
                    cfCard,
                    AutoMixStrings.text(activity, "advanced_crossfade"),
                    expandAdvancedCf[0],
                    () -> {
                        expandAdvancedCf[0] = !expandAdvancedCf[0];
                        rebuild[0].run();
                    }
            );
            if (expandAdvancedCf[0]) {
                cfCard.addView(page.separator(), page.sepParams());
                page.addNavigationRow(
                        cfCard,
                        AutoMixStrings.text(activity, "fade_curve"),
                        describeFadeCurve(activity),
                        () -> openFadeCurvePicker(activity, rebuild[0])
                );
                cfCard.addView(page.separator(), page.sepParams());
                page.addNavigationRow(
                        cfCard,
                        AutoMixStrings.text(activity, "range_title"),
                        describeTempoRange(activity),
                        () -> openTempoRangePicker(activity, rebuild[0])
                );
            }
            content.addView(cfCard, page.cardParams());

            // -----------------------------------------------------------------
            // Section 2: AUTOMIX
            // -----------------------------------------------------------------
            content.addView(page.sectionHeader(AutoMixStrings.text(activity, "section_automix")));
            LinearLayout amCard = page.card();

            page.addSwitchRow(
                    amCard,
                    AutoMixStrings.text(activity, "automix_enable"),
                    AutoMixStrings.text(activity, "automix_enable_summary"),
                    AutoMixPrefs.isEnabled(activity),
                    checked -> {
                        AutoMixPrefs.setEnabled(activity, checked);
                        rebuild[0].run();
                        if (AutoMixModelPolicy.shouldPromptOnAutoMixEnabled(
                                checked,
                                AutoMixPrefs.hasShownAutoMixModelPrompt(activity),
                                AutoMixModelDownloader.hasInstalledModel(activity))) {
                            AutoMixPrefs.setAutoMixModelPromptShown(activity, true);
                            showAutoMixModelPrompt(activity);
                        }
                    }
            );
            amCard.addView(page.separator(), page.sepParams());

            int separation = AutoMixPrefs.getSpectralSeparation(activity);
            page.addSliderRow(
                    amCard,
                    AutoMixStrings.text(activity, "spectral_separation"),
                    AutoMixStrings.text(activity, "spectral_separation_summary", separation),
                    0,
                    100,
                    5,
                    separation,
                    value -> {
                        AutoMixPrefs.setSpectralSeparation(activity, value);
                        return AutoMixStrings.text(activity, "spectral_separation_summary", value);
                    }
            );
            amCard.addView(page.separator(), page.sepParams());

            page.addSwitchRow(
                    amCard,
                    AutoMixStrings.text(activity, "protect_vocals"),
                    AutoMixStrings.text(activity, "protect_vocals_summary"),
                    AutoMixPrefs.isProtectVocalsEnabled(activity),
                    checked -> AutoMixPrefs.setProtectVocalsEnabled(activity, checked)
            );
            amCard.addView(page.separator(), page.sepParams());

            page.addSwitchRow(
                    amCard,
                    AutoMixStrings.text(activity, "beat_matching"),
                    AutoMixStrings.text(activity, "beat_matching_summary"),
                    AutoMixPrefs.isBeatMatchingEnabled(activity),
                    checked -> AutoMixPrefs.setBeatMatchingEnabled(activity, checked)
            );
            amCard.addView(page.separator(), page.sepParams());

            int settleMs = AutoMixPrefs.getSpeedSettleMs(activity);
            page.addSliderRow(
                    amCard,
                    AutoMixStrings.text(activity, "speed_settle_time"),
                    AutoMixStrings.text(activity, "speed_settle_summary", settleMs),
                    1000,
                    10000,
                    500,
                    settleMs,
                    value -> {
                        AutoMixPrefs.setSpeedSettleMs(activity, value);
                        return AutoMixStrings.text(activity, "speed_settle_summary", value);
                    }
            );
            amCard.addView(page.separator(), page.sepParams());

            page.addExpandableRow(
                    amCard,
                    AutoMixStrings.text(activity, "disable_automix_for"),
                    expandDisableAm[0],
                    () -> {
                        expandDisableAm[0] = !expandDisableAm[0];
                        rebuild[0].run();
                    }
            );
            if (expandDisableAm[0]) {
                amCard.addView(page.separator(), page.sepParams());
                page.addSwitchRow(
                        amCard,
                        AutoMixStrings.text(activity, "disable_same_album"),
                        null,
                        AutoMixPrefs.isDisableAutoMixSameAlbum(activity),
                        checked -> AutoMixPrefs.setDisableAutoMixSameAlbum(activity, checked)
                );
                amCard.addView(page.separator(), page.sepParams());
                page.addSwitchRow(
                        amCard,
                        AutoMixStrings.text(activity, "disable_short_tracks"),
                        null,
                        AutoMixPrefs.isDisableAutoMixShortTracks(activity),
                        checked -> AutoMixPrefs.setDisableAutoMixShortTracks(activity, checked)
                );
                amCard.addView(page.separator(), page.sepParams());
                page.addSwitchRow(
                        amCard,
                        AutoMixStrings.text(activity, "disable_large_bpm"),
                        null,
                        AutoMixPrefs.isDisableAutoMixLargeBpm(activity),
                        checked -> AutoMixPrefs.setDisableAutoMixLargeBpm(activity, checked)
                );
                amCard.addView(page.separator(), page.sepParams());
                page.addSwitchRow(
                        amCard,
                        AutoMixStrings.text(activity, "beat_align_title"),
                        AutoMixStrings.text(activity, "beat_align_summary"),
                        AutoMixPrefs.isBeatAlignEnabled(activity),
                        checked -> AutoMixPrefs.setBeatAlignEnabled(activity, checked)
                );
            }

            LinearLayout.LayoutParams lastCardLp = page.cardParams();
            lastCardLp.bottomMargin = page.dp(24);
            content.addView(amCard, lastCardLp);
        };

        page.dialog.setOnDismissListener(d -> AutoMixPrefs.syncAppleCrossfadePrefs(activity));
        rebuild[0].run();
    }

    private static String describeFadeCurve(Context ctx) {
        return switch (AutoMixPrefs.getFadeCurve(ctx)) {
            case AutoMixPrefs.CURVE_LOGARITHMIC -> AutoMixStrings.text(ctx, "fade_curve_log");
            case AutoMixPrefs.CURVE_LINEAR -> AutoMixStrings.text(ctx, "fade_curve_linear");
            default -> AutoMixStrings.text(ctx, "fade_curve_equal_power");
        };
    }

    private static String describeTempoRange(Context ctx) {
        return switch (AutoMixPrefs.getTempoRange(ctx)) {
            case AutoMixPrefs.RANGE_SUBTLE -> AutoMixStrings.text(ctx, "range_subtle");
            case AutoMixPrefs.RANGE_WIDE -> AutoMixStrings.text(ctx, "range_wide");
            default -> AutoMixStrings.text(ctx, "range_balanced");
        };
    }

    private static void openFadeCurvePicker(Activity activity, Runnable onChanged) {
        String[] choices = new String[]{
                AutoMixStrings.text(activity, "fade_curve_equal_power"),
                AutoMixStrings.text(activity, "fade_curve_log"),
                AutoMixStrings.text(activity, "fade_curve_linear")
        };
        new AlertDialog.Builder(activity)
                .setTitle(AutoMixStrings.text(activity, "fade_curve"))
                .setSingleChoiceItems(choices, AutoMixPrefs.getFadeCurve(activity), (d, which) -> {
                    AutoMixPrefs.setFadeCurve(activity, which);
                    if (onChanged != null) onChanged.run();
                })
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void openTempoRangePicker(Activity activity, Runnable onChanged) {
        String[] choices = new String[]{
                AutoMixStrings.text(activity, "range_subtle"),
                AutoMixStrings.text(activity, "range_balanced"),
                AutoMixStrings.text(activity, "range_wide")
        };
        new AlertDialog.Builder(activity)
                .setTitle(AutoMixStrings.text(activity, "range_title"))
                .setSingleChoiceItems(choices, AutoMixPrefs.getTempoRange(activity), (d, which) -> {
                    AutoMixPrefs.setTempoRange(activity, which);
                    if (onChanged != null) onChanged.run();
                })
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void showAutoMixModelPrompt(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || AutoMixModelDownloader.isDownloading()) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(AutoMixStrings.text(activity, "model_prompt_automix_title"))
                .setMessage(AutoMixStrings.text(activity, "model_prompt_automix_message"))
                .setPositiveButton(AutoMixStrings.text(activity, "model_prompt_download"),
                        (d, which) -> startModelDownload(activity))
                .setNegativeButton(AutoMixStrings.text(activity, "model_prompt_not_now"), null)
                .show();
    }

    private static void showAutomaticCrossfadeModelPrompt(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || AutoMixModelDownloader.isDownloading()) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(AutoMixStrings.text(activity, "model_prompt_autocrossfade_title"))
                .setMessage(AutoMixStrings.text(activity, "model_prompt_autocrossfade_message"))
                .setPositiveButton(AutoMixStrings.text(activity, "model_prompt_install"),
                        (d, which) -> startModelDownload(activity))
                .setNegativeButton(AutoMixStrings.text(activity, "model_prompt_not_now"), null)
                .show();
    }

    private static void startModelDownload(final Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || AutoMixModelDownloader.isDownloading()) {
            return;
        }
        float density = activity.getResources().getDisplayMetrics().density;
        int hPad = Math.round(24f * density);
        int vPad = Math.round(16f * density);

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(hPad, vPad, hPad, vPad);

        final TextView status = new TextView(activity);
        status.setText(AutoMixStrings.text(activity, "model_downloading_starting"));
        status.setTextSize(14f);
        container.addView(status, new LinearLayout.LayoutParams(-1, -2));

        final ProgressBar progress = new ProgressBar(
                activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setIndeterminate(true);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, -2);
        barLp.topMargin = Math.round(12f * density);
        container.addView(progress, barLp);

        final AutoMixModelDownloader.DownloadHandle[] handle =
                new AutoMixModelDownloader.DownloadHandle[1];

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(AutoMixStrings.text(activity, "model_downloading_title"))
                .setView(container)
                .setCancelable(false)
                .setNegativeButton(android.R.string.cancel, (d, which) -> {
                    if (handle[0] != null) handle[0].cancel();
                })
                .create();
        dialog.show();

        handle[0] = AutoMixModelDownloader.downloadModel(activity, new AutoMixModelDownloader.DownloadListener() {
            @Override
            public void onProgress(long downloadedBytes, long totalBytes) {
                if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                if (progress.isIndeterminate()) progress.setIndeterminate(false);
                int pct = (int) Math.min(100L, (downloadedBytes * 100L) / Math.max(1L, totalBytes));
                progress.setProgress(pct);
                status.setText(AutoMixStrings.text(
                        activity,
                        "model_downloading_progress",
                        pct,
                        downloadedBytes / (1024f * 1024f),
                        totalBytes / (1024f * 1024f)));
            }

            @Override
            public void onSuccess() {
                dismissSafely(dialog);
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    Toast.makeText(
                            activity,
                            AutoMixStrings.text(activity, "model_download_complete"),
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onError(String reason) {
                dismissSafely(dialog);
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    new AlertDialog.Builder(activity)
                            .setTitle(AutoMixStrings.text(activity, "model_downloading_title"))
                            .setMessage(AutoMixStrings.text(activity, "model_download_failed"))
                            .setPositiveButton(AutoMixStrings.text(activity, "model_download_retry"),
                                    (d, which) -> startModelDownload(activity))
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                }
            }

            @Override
            public void onCancelled() {
                dismissSafely(dialog);
            }
        });
    }

    private static void dismissSafely(AlertDialog dialog) {
        if (dialog == null) return;
        try {
            if (dialog.isShowing()) dialog.dismiss();
        } catch (IllegalArgumentException ignored) {
        }
    }

    private interface IntSummaryFormatter {
        String onChanged(int value);
    }

    private static final class Page {
        final Activity activity;
        final Dialog dialog;
        final LinearLayout root;
        final boolean dark;
        final int background;
        final int primary;
        final int secondary;
        final int accent;
        final int cardFill;
        final int separatorColor;
        final int switchOffTrack;
        final Typeface regular;
        final Typeface semibold;

        Page(Activity activity, String title) {
            this.activity = activity;
            this.dark = (activity.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            background = dark ? 0xFF000000 : 0xFFF2F2F7;
            primary = dark ? 0xFFFFFFFF : 0xFF000000;
            secondary = dark ? 0xFF8E8E93 : 0xFF6C6C70;
            accent = MaterialYouAccent.forSurface(activity, dark, dark ? 0xFF0A84FF : 0xFF007AFF);
            cardFill = dark ? 0xFF161618 : 0xFFFFFFFF;
            separatorColor = dark ? 0xFF2C2C2E : 0xFFE5E5EA;
            switchOffTrack = dark ? 0xFF2C2C2E : 0xFFD1D1D6;

            regular = Typeface.create("sans-serif", Typeface.NORMAL);
            semibold = Typeface.create("sans-serif-medium", Typeface.NORMAL);

            dialog = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(background));
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                window.setStatusBarColor(background);
                window.setNavigationBarColor(background);
            }

            root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(background);
            root.setFitsSystemWindows(true);

            android.widget.FrameLayout bar = new android.widget.FrameLayout(activity);
            bar.setPadding(dp(16), dp(10), dp(16), dp(10));

            ImageButton back = new ImageButton(activity);
            back.setImageDrawable(makeBackArrowDrawable(primary));
            back.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
            back.setBackground(circleButtonBg());
            back.setOnClickListener(v -> dialog.dismiss());
            android.widget.FrameLayout.LayoutParams backLp =
                    new android.widget.FrameLayout.LayoutParams(dp(40), dp(40), Gravity.START | Gravity.CENTER_VERTICAL);
            bar.addView(back, backLp);

            TextView titleTv = text(title, 18, true, primary);
            titleTv.setSingleLine(true);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            titleTv.setGravity(Gravity.CENTER);
            android.widget.FrameLayout.LayoutParams titleLp =
                    new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
            titleLp.leftMargin = dp(52);
            titleLp.rightMargin = dp(52);
            bar.addView(titleTv, titleLp);

            root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
            dialog.setContentView(root);
            dialog.show();
            applyLightBar(window, !dark);
        }

        LinearLayout createScrollBody() {
            ScrollView scroll = new ScrollView(activity);
            scroll.setFillViewport(true);
            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(16), dp(2), dp(16), dp(24));
            scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
            return content;
        }

        TextView sectionHeader(String title) {
            TextView tv = text(title.toUpperCase(), 13, false, secondary);
            tv.setLetterSpacing(0.04f);
            tv.setPadding(dp(16), dp(18), dp(16), dp(8));
            return tv;
        }

        LinearLayout card() {
            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(round(cardFill, 20));
            card.setClipToOutline(true);
            card.setPadding(0, 0, 0, 0);
            return card;
        }

        LinearLayout.LayoutParams cardParams() {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(6);
            return lp;
        }

        View separator() {
            View v = new View(activity);
            v.setBackgroundColor(separatorColor);
            return v;
        }

        LinearLayout.LayoutParams sepParams() {
            return new LinearLayout.LayoutParams(-1, 1);
        }

        void addSwitchRow(LinearLayout parent, String title, String summary,
                          boolean checked, BooleanConsumer onChanged) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(ripple(0));
            row.setPadding(dp(20), dp(16), dp(20), dp(16));

            LinearLayout labels = new LinearLayout(activity);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(title, 16, false, primary));
            if (summary != null && !summary.isEmpty()) {
                TextView sumTv = text(summary, 13.5f, false, secondary);
                sumTv.setLineSpacing(dp(2), 1f);
                sumTv.setPadding(0, dp(3), 0, 0);
                labels.addView(sumTv);
            }
            LinearLayout.LayoutParams labelsLp = new LinearLayout.LayoutParams(0, -2, 1f);
            labelsLp.rightMargin = dp(16);
            row.addView(labels, labelsLp);

            final Switch sw = new Switch(activity);
            sw.setShowText(false);
            sw.setTrackDrawable(makeAppleTrack());
            sw.setThumbDrawable(makeAppleThumb());
            sw.setChecked(checked);
            sw.setOnCheckedChangeListener((btn, isChecked) -> {
                if (onChanged != null) onChanged.accept(isChecked);
            });
            row.addView(sw);
            row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
            parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        void addSliderRow(LinearLayout parent, String title, String initialSummary,
                          final int min, final int max, final int step, int initialValue,
                          final IntSummaryFormatter onChanged) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(20), dp(16), dp(20), dp(16));

            LinearLayout labels = new LinearLayout(activity);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(title, 16, false, primary));
            final TextView sumTv = text(initialSummary, 13.5f, false, secondary);
            sumTv.setLineSpacing(dp(2), 1f);
            sumTv.setPadding(0, dp(3), 0, 0);
            labels.addView(sumTv);
            LinearLayout.LayoutParams labelsLp = new LinearLayout.LayoutParams(0, -2, 1f);
            labelsLp.rightMargin = dp(12);
            row.addView(labels, labelsLp);

            SeekBar bar = new SeekBar(activity);
            int totalSteps = Math.max(1, (max - min) / step);
            bar.setMax(totalSteps);
            bar.setProgress(Math.max(0, Math.min(totalSteps, (initialValue - min) / step)));
            ColorStateList accentList = ColorStateList.valueOf(accent);
            bar.setProgressTintList(accentList);
            bar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(dark ? 0xFF3A3A3C : 0xFFC7C7CC));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    int value = min + progress * step;
                    if (onChanged != null) {
                        String nextSummary = onChanged.onChanged(value);
                        if (nextSummary != null) sumTv.setText(nextSummary);
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {}

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {}
            });
            row.addView(bar, new LinearLayout.LayoutParams(dp(145), -2));
            parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        void addExpandableRow(LinearLayout parent, String title, boolean expanded, Runnable onClick) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(ripple(0));
            row.setPadding(dp(20), dp(16), dp(20), dp(16));

            TextView titleTv = text(title, 16, false, primary);
            row.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView chevron = text(expanded ? "⌃" : "⌄", 17, false, secondary);
            chevron.setPadding(dp(8), 0, dp(2), 0);
            row.addView(chevron);

            row.setOnClickListener(v -> onClick.run());
            parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        void addNavigationRow(LinearLayout parent, String title, String valueLabel, Runnable onClick) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(ripple(0));
            row.setPadding(dp(20), dp(16), dp(20), dp(16));

            LinearLayout labels = new LinearLayout(activity);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(title, 16, false, primary));
            if (valueLabel != null && !valueLabel.isEmpty()) {
                TextView sub = text(valueLabel, 13.5f, false, secondary);
                sub.setLineSpacing(dp(2), 1f);
                sub.setPadding(0, dp(3), 0, 0);
                labels.addView(sub);
            }
            row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView chev = text("›", 20, false, secondary);
            chev.setPadding(dp(8), 0, dp(2), 0);
            row.addView(chev);
            row.setOnClickListener(v -> onClick.run());
            parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        Drawable makeBackArrowDrawable(final int color) {
            final int size = dp(20);
            final float stroke = Math.max(2f, dp(2));
            return new Drawable() {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

                {
                    paint.setColor(color);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(stroke);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setStrokeJoin(Paint.Join.ROUND);
                }

                @Override
                public void draw(Canvas canvas) {
                    Rect b = getBounds();
                    float cx = b.exactCenterX();
                    float cy = b.exactCenterY();
                    float r = dp(6);
                    Path p = new Path();
                    p.moveTo(cx + r, cy);
                    p.lineTo(cx - r, cy);
                    p.moveTo(cx - r * 0.15f, cy - r * 0.85f);
                    p.lineTo(cx - r, cy);
                    p.lineTo(cx - r * 0.15f, cy + r * 0.85f);
                    canvas.drawPath(p, paint);
                }

                @Override
                public void setAlpha(int alpha) {
                    paint.setAlpha(alpha);
                }

                @Override
                public void setColorFilter(ColorFilter colorFilter) {
                    paint.setColorFilter(colorFilter);
                }

                @Override
                public int getOpacity() {
                    return PixelFormat.TRANSLUCENT;
                }

                @Override
                public int getIntrinsicWidth() {
                    return size;
                }

                @Override
                public int getIntrinsicHeight() {
                    return size;
                }
            };
        }

        Drawable circleButtonBg() {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(dark ? 0xFF242426 : 0xFFE5E5EA);
            bg.setStroke(Math.max(1, dp(1)), dark ? 0x33FFFFFF : 0x1A000000);
            GradientDrawable mask = new GradientDrawable();
            mask.setShape(GradientDrawable.OVAL);
            mask.setColor(Color.WHITE);
            return new RippleDrawable(ColorStateList.valueOf(0x33888888), bg, mask);
        }

        Drawable makeAppleTrack() {
            GradientDrawable on = new GradientDrawable();
            on.setShape(GradientDrawable.RECTANGLE);
            on.setCornerRadius(dp(15));
            on.setColor(accent);
            on.setSize(dp(52), dp(30));

            GradientDrawable off = new GradientDrawable();
            off.setShape(GradientDrawable.RECTANGLE);
            off.setCornerRadius(dp(15));
            off.setColor(switchOffTrack);
            off.setSize(dp(52), dp(30));

            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{android.R.attr.state_checked}, on);
            states.addState(new int[]{}, off);
            return states;
        }

        Drawable makeAppleThumb() {
            GradientDrawable onCircle = new GradientDrawable();
            onCircle.setShape(GradientDrawable.OVAL);
            onCircle.setColor(Color.WHITE);
            onCircle.setSize(dp(24), dp(24));
            LayerDrawable onLayer = new LayerDrawable(new Drawable[]{onCircle});
            onLayer.setLayerInset(0, dp(3), dp(3), dp(3), dp(3));

            GradientDrawable offCircle = new GradientDrawable();
            offCircle.setShape(GradientDrawable.OVAL);
            offCircle.setColor(Color.WHITE);
            offCircle.setSize(dp(18), dp(18));
            LayerDrawable offLayer = new LayerDrawable(new Drawable[]{offCircle});
            offLayer.setLayerInset(0, dp(6), dp(6), dp(6), dp(6));

            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{android.R.attr.state_checked}, onLayer);
            states.addState(new int[]{}, offLayer);
            return states;
        }

        TextView text(String value, float sizeSp, boolean bold, int color) {
            TextView tv = new TextView(activity);
            tv.setText(value);
            tv.setTextSize(sizeSp);
            tv.setTypeface(bold ? semibold : regular);
            tv.setTextColor(color);
            return tv;
        }

        GradientDrawable round(int color, int radiusDp) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(color);
            bg.setCornerRadius(dp(radiusDp));
            return bg;
        }

        RippleDrawable ripple(int fillColor) {
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(dp(10));
            return new RippleDrawable(ColorStateList.valueOf(0x33888888),
                    fillColor == 0 ? null : new ColorDrawable(fillColor), mask);
        }

        int dp(int value) {
            return Math.round(value * activity.getResources().getDisplayMetrics().density);
        }

        private static int id(Context ctx, String type, String name) {
            return ctx.getResources().getIdentifier(name, type, ctx.getPackageName());
        }

        @SuppressWarnings("deprecation")
        private static void applyLightBar(Window window, boolean light) {
            if (window == null) return;
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(light ? flags : 0, flags);
                    ctrl.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                }
            } else {
                int vis = window.getDecorView().getSystemUiVisibility();
                int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                window.getDecorView().setSystemUiVisibility(light ? (vis | flags) : (vis & ~flags));
            }
        }
    }
}
