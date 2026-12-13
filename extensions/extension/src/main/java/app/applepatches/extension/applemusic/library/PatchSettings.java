package app.applepatches.extension.applemusic.library;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.Toast;

import app.applepatches.extension.applemusic.appearance.SettingsPage;
import app.applepatches.extension.applemusic.automix.AutoMixSettings;
import app.applepatches.extension.applemusic.font.FontController;
import app.applepatches.extension.applemusic.glass.GlassSettings;
import app.applepatches.extension.applemusic.immersive.ImmersiveSettings;
import app.applepatches.extension.applemusic.lyrics.LrclibController;
import app.applepatches.extension.applemusic.quality.BinauralSettings;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PatchSettings {
    private static final String TITLE = "Apple Patches";
    private static final String GITHUB_PROFILE = "https://github.com/apple-bonkers";
    private static WeakReference<Activity> owner = new WeakReference<>(null);

    private PatchSettings() {}

    // Each selected patch enables its own entry. Its resources may otherwise be absent.
    static boolean customFont() { return false; }
    static boolean navigation() { return false; }
    static boolean liquidGlass() { return false; }
    static boolean immersive() { return false; }
    static boolean lyrics() { return false; }
    static boolean libraryTools() { return false; }
    static boolean metadataRepair() { return false; }
    static boolean unavailableRepair() { return false; }
    static boolean discord() { return false; }
    static boolean autoMix() { return false; }

    public static void attach(Object fragment) {
        try {
            owner = new WeakReference<>((Activity) MusicReflection.call(fragment, "getActivity"));
        } catch (ReflectiveOperationException | RuntimeException error) {
            owner.clear();
            Log.w(TITLE, "Could not attach to Apple Music settings", error);
        }
    }

    public static List<?> withEntry(List<?> items) {
        WeakReference<Activity> reference = owner;
        Activity activity = reference.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return items;
        try {
            String lyricsTitle = lyrics() ? LrclibController.settingsTitle(activity) : null;
            if (!hasAppearance() && lyricsTitle == null && !BinauralSettings.available()
                    && !autoMix() && !hasLibrary() && !discord()) return items;

            Object action = MusicReflection.action(() -> {
                Activity current = reference.get();
                if (current != null && !current.isFinishing() && !current.isDestroyed()) {
                    new Page(current, lyricsTitle);
                }
            });
            Object row = MusicReflection.create("com.apple.android.music.settings2.model.b$b$b",
                    TITLE, null, false, null, null, action, 382);
            Object category = MusicReflection.create("com.apple.android.music.settings2.model.b$a",
                    null, Collections.singletonList(row), null, 59);
            List<Object> result = new ArrayList<>(items);
            result.add(Math.min(1, result.size()), category);
            return result;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(TITLE, "Could not add the patch settings entry", error);
            return items;
        }
    }

    private static boolean hasAppearance() {
        return customFont() || navigation() || hasGlass() || immersive();
    }

    private static boolean hasGlass() {
        return Build.VERSION.SDK_INT >= 33 && liquidGlass();
    }

    private static boolean hasLibrary() {
        return libraryTools() || metadataRepair() || unavailableRepair();
    }

    public static String label(Context context, String key) {
        return context.getString(LibraryStrings.id(context, "string", "applepatches_settings_" + key));
    }

    static String backLabel(Context context) {
        return label(context, "back");
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();

        Page(Activity activity, String lyricsTitle) {
            super(activity, TITLE, backLabel(activity));
            if (hasAppearance()) showAppearance(section("appearance"));
            if (lyricsTitle != null) {
                entry(section("lyrics"), lyricsTitle, () -> LrclibController.openSettings(activity));
            }
            if (BinauralSettings.available() || autoMix()) {
                LinearLayout audio = section("audio");
                if (autoMix()) {
                    addActionRow(audio, AutoMixSettings.title(activity), AutoMixSettings.summary(activity),
                            () -> AutoMixSettings.open(activity));
                }
                if (BinauralSettings.available()) {
                    entry(audio, BinauralSettings.title(activity), () -> BinauralSettings.open(activity));
                }
            }
            if (hasLibrary()) {
                LinearLayout library = section("library");
                if (libraryTools()) entry(library, label(activity, "backup"), this::showBackup);
                if (metadataRepair()) entry(library, MetadataStrings.text(activity, "scan_action"),
                        () -> MetadataRepair.open(activity));
                if (unavailableRepair()) entry(library, UnavailableStrings.text(activity, "scan_action"),
                        () -> UnavailableRepair.open(activity));
            }
            if (discord()) {
                entry(section("services"), "Discord Rich Presence", () -> DiscordSettings.open(activity));
            }
            body.addView(sectionHeader("GitHub"));
            LinearLayout links = addListGroup(body);
            Drawable mark = icon("github");
            mark.setTint(primary);
            addActionRow(links, label(activity, "repository"), "apple-bonkers/morphe-patches", mark,
                    () -> openLink(GITHUB_PROFILE + "/morphe-patches"));
        }

        private Drawable icon(String name) {
            int id = LibraryStrings.id(activity, "drawable", "applepatches_settings_" + name);
            return activity.getDrawable(id).mutate();
        }

        private void openLink(String url) {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException | SecurityException error) {
                Toast.makeText(activity, label(activity, "link_error"), Toast.LENGTH_SHORT).show();
            }
        }

        private LinearLayout section(String key) {
            body.addView(sectionHeader(label(activity, key)));
            return addListGroup(body);
        }

        private void entry(LinearLayout group, String title, Runnable open) {
            addActionRow(group, title, null, open);
        }

        private void showAppearance(LinearLayout group) {
            group.removeAllViews();
            if (customFont()) entry(group, FontController.settingsTitle(activity),
                    () -> FontController.openSettings(activity));
            if (navigation()) entry(group, MenuSettings.title(activity), () -> MenuSettings.open(activity));
            if (hasGlass()) entry(group, label(activity, "glass"), () -> new GlassSettings(activity));
            if (immersive()) {
                addActionRow(group, ImmersiveSettings.settingsTitle(activity), ImmersiveSettings.summary(activity),
                        () -> ImmersiveSettings.open(activity, () -> {
                            if (dialog.isShowing()) showAppearance(group);
                        }));
            }
        }

        private void showBackup() {
            SettingsPage page = new SettingsPage(activity, label(activity, "backup"), backLabel(activity));
            LinearLayout group = page.addListGroup(page.createScrollBody());
            String[] labels = {"export_all", "export_playlists", "import_backup"};
            for (int i = 0; i < labels.length; i++) {
                int action = i;
                page.addActionRow(group, LibraryStrings.text(activity, labels[i]), null,
                        () -> LibraryTools.open(activity, action));
            }
        }
    }
}
