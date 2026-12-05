package app.applepatches.extension.applemusic.discord;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class DiscordRpcUi {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService UI_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ApplepatchesDiscordUi");
        t.setDaemon(true);
        return t;
    });

    private DiscordRpcUi() {}

    static void openSettings(final Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        DiscordRpcController.initialize(activity);

        final Page page = new Page(activity, DiscordRpcStrings.text(activity, "settings_title"));
        final LinearLayout content = page.createScrollBody();

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            content.removeAllViews();
            boolean signedIn = DiscordRpcPrefs.isSignedIn(activity);
            String username = DiscordRpcPrefs.getUsername(activity);

            // Account card
            content.addView(page.sectionHeader(DiscordRpcStrings.text(activity, "section_account")));
            LinearLayout accountCard = page.card();
            String accountLabel = signedIn
                    ? (username.isEmpty()
                        ? DiscordRpcStrings.text(activity, "account_signed_in")
                        : DiscordRpcStrings.text(activity, "account_signed_in_as", username))
                    : DiscordRpcStrings.text(activity, "account_not_signed_in");
            accountCard.addView(page.text(accountLabel, 15, true, signedIn ? page.primary : page.secondary));

            TextView statusTv = page.text(describeStatus(activity, DiscordRpcController.getGatewayStatus(), signedIn),
                    13, false, page.secondary);
            statusTv.setPadding(0, page.dp(4), 0, page.dp(8));
            accountCard.addView(statusTv);

            accountCard.addView(page.separator(), page.sepParams());
            if (!signedIn) {
                page.addActionRow(
                        accountCard,
                        DiscordRpcStrings.text(activity, "sign_in_discord"),
                        page.accent,
                        () -> openDiscordWebLogin(activity, () -> {
                            DiscordRpcController.refreshFromPrefs(activity);
                            rebuild[0].run();
                        })
                );
                accountCard.addView(page.separator(), page.sepParams());
                page.addActionRow(
                        accountCard,
                        DiscordRpcStrings.text(activity, "paste_token_fallback"),
                        page.secondary,
                        () -> openManualTokenDialog(activity, () -> {
                            DiscordRpcController.refreshFromPrefs(activity);
                            rebuild[0].run();
                        })
                );
            } else {
                page.addActionRow(
                        accountCard,
                        DiscordRpcStrings.text(activity, "sign_out_discord"),
                        page.accent,
                        () -> {
                            DiscordRpcPrefs.clearAccount(activity);
                            DiscordRpcController.refreshFromPrefs(activity);
                            rebuild[0].run();
                        }
                );
            }
            content.addView(accountCard, page.cardParams());

            // Presence options
            content.addView(page.sectionHeader(DiscordRpcStrings.text(activity, "section_options")));
            LinearLayout optionsCard = page.card();
            page.addSwitchRow(
                    optionsCard,
                    DiscordRpcStrings.text(activity, "enabled"),
                    DiscordRpcStrings.text(activity, "enabled_summary"),
                    DiscordRpcPrefs.isEnabled(activity),
                    checked -> {
                        DiscordRpcPrefs.setEnabled(activity, checked);
                        DiscordRpcController.refreshFromPrefs(activity);
                    }
            );
            optionsCard.addView(page.separator(), page.sepParams());
            page.addSwitchRow(
                    optionsCard,
                    DiscordRpcStrings.text(activity, "clear_on_pause"),
                    DiscordRpcStrings.text(activity, "clear_on_pause_summary"),
                    DiscordRpcPrefs.isClearOnPause(activity),
                    checked -> {
                        DiscordRpcPrefs.setClearOnPause(activity, checked);
                        DiscordRpcController.refreshFromPrefs(activity);
                    }
            );
            optionsCard.addView(page.separator(), page.sepParams());
            page.addSwitchRow(
                    optionsCard,
                    DiscordRpcStrings.text(activity, "show_artwork"),
                    DiscordRpcStrings.text(activity, "show_artwork_summary"),
                    DiscordRpcPrefs.isShowArtwork(activity),
                    checked -> {
                        DiscordRpcPrefs.setShowArtwork(activity, checked);
                        DiscordRpcController.refreshFromPrefs(activity);
                    }
            );
            optionsCard.addView(page.separator(), page.sepParams());
            page.addSwitchRow(
                    optionsCard,
                    DiscordRpcStrings.text(activity, "show_timestamps"),
                    DiscordRpcStrings.text(activity, "show_timestamps_summary"),
                    DiscordRpcPrefs.isShowTimestamps(activity),
                    checked -> {
                        DiscordRpcPrefs.setShowTimestamps(activity, checked);
                        DiscordRpcController.refreshFromPrefs(activity);
                    }
            );
            optionsCard.addView(page.separator(), page.sepParams());
            page.addSwitchRow(
                    optionsCard,
                    DiscordRpcStrings.text(activity, "show_album"),
                    DiscordRpcStrings.text(activity, "show_album_summary"),
                    DiscordRpcPrefs.isShowAlbum(activity),
                    checked -> {
                        DiscordRpcPrefs.setShowAlbum(activity, checked);
                        DiscordRpcController.refreshFromPrefs(activity);
                    }
            );
            optionsCard.addView(page.separator(), page.sepParams());
            page.addSwitchRow(
                    optionsCard,
                    DiscordRpcStrings.text(activity, "show_button"),
                    DiscordRpcStrings.text(activity, "show_button_summary"),
                    DiscordRpcPrefs.isShowButton(activity),
                    checked -> {
                        DiscordRpcPrefs.setShowButton(activity, checked);
                        DiscordRpcController.refreshFromPrefs(activity);
                    }
            );
            content.addView(optionsCard, page.cardParams());

            TextView note = page.text(DiscordRpcStrings.text(activity, "about"), 13, false, page.secondary);
            note.setLineSpacing(page.dp(3), 1f);
            note.setPadding(page.dp(4), page.dp(12), page.dp(4), page.dp(24));
            content.addView(note);
        };

        DiscordRpcController.setStatusListener(s -> MAIN.post(() -> {
            if (page.isShowing()) rebuild[0].run();
        }));
        page.dialog.setOnDismissListener(d -> DiscordRpcController.setStatusListener(null));

        rebuild[0].run();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private static void openDiscordWebLogin(final Activity activity, final Runnable onSignedIn) {
        final Page page = new Page(activity, DiscordRpcStrings.text(activity, "login_title"));
        final WebView webView = new WebView(activity);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        String defaultUa = ws.getUserAgentString();
        if (defaultUa != null && defaultUa.contains("; wv)")) {
            ws.setUserAgentString(defaultUa.replace("; wv)", ")"));
        }

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        final boolean[] captured = new boolean[]{false};
        final boolean[] dismissed = new boolean[]{false};
        final Runnable tryExtractToken = () -> {
            if (captured[0] || dismissed[0] || !page.isShowing()) return;
            String js = "(function(){"
                    + "try{"
                    + "var f=document.createElement('iframe');"
                    + "document.body.appendChild(f);"
                    + "var t=f.contentWindow.localStorage.token;"
                    + "f.remove();"
                    + "if(t){return t.replace(/^\"|\"$/g,'');}"
                    + "}catch(e){}"
                    + "try{var t2=window.localStorage.getItem('token');if(t2)return t2.replace(/^\"|\"$/g,'');}catch(e2){}"
                    + "return '';"
                    + "})();";
            webView.evaluateJavascript(js, value -> {
                if (captured[0] || dismissed[0] || value == null) return;
                String clean = value.trim();
                if (clean.startsWith("\"") && clean.endsWith("\"") && clean.length() >= 2) {
                    clean = clean.substring(1, clean.length() - 1);
                }
                if (clean.isEmpty() || "null".equals(clean)) return;
                captured[0] = true;
                final String token = clean;
                UI_EXECUTOR.execute(() -> {
                    String username = DiscordArtworkResolver.fetchUsername(token);
                    MAIN.post(() -> {
                        if (dismissed[0]) return;
                        if (username != null) {
                            DiscordRpcPrefs.setToken(activity, token);
                            DiscordRpcPrefs.setUsername(activity, username);
                            Toast.makeText(activity,
                                    DiscordRpcStrings.text(activity, "login_success", username),
                                    Toast.LENGTH_SHORT).show();
                            page.dismiss();
                            if (onSignedIn != null) onSignedIn.run();
                        } else {
                            captured[0] = false;
                        }
                    });
                });
            });
        };

        final Runnable[] pollToken = new Runnable[1];
        pollToken[0] = () -> {
            if (captured[0] || dismissed[0] || !page.isShowing()) return;
            String currentUrl = webView.getUrl();
            if (currentUrl != null && (currentUrl.contains("discord.com/app") || currentUrl.contains("discord.com/channels"))) {
                tryExtractToken.run();
            }
            MAIN.postDelayed(pollToken[0], 1200L);
        };

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url == null) return false;
                return !(url.startsWith("https://") || url.startsWith("http://"));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url != null && (url.contains("discord.com/app") || url.contains("discord.com/channels"))) {
                    tryExtractToken.run();
                    MAIN.postDelayed(tryExtractToken, 1000L);
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                super.doUpdateVisitedHistory(view, url, isReload);
                if (url != null && (url.contains("discord.com/app") || url.contains("discord.com/channels"))) {
                    tryExtractToken.run();
                    MAIN.postDelayed(tryExtractToken, 1000L);
                }
            }
        });

        page.setBody(webView);
        page.dialog.setOnDismissListener(d -> {
            dismissed[0] = true;
            MAIN.removeCallbacks(pollToken[0]);
            webView.destroy();
        });
        webView.loadUrl("https://discord.com/login");
        MAIN.postDelayed(pollToken[0], 1500L);
    }

    private static void openManualTokenDialog(final Activity activity, final Runnable onSignedIn) {
        final Page page = new Page(activity, DiscordRpcStrings.text(activity, "paste_token_title"));
        LinearLayout content = page.createScrollBody();

        TextView hintTv = page.text(DiscordRpcStrings.text(activity, "paste_token_desc"), 13, false, page.secondary);
        hintTv.setPadding(0, 0, 0, page.dp(10));
        content.addView(hintTv);

        final EditText input = new EditText(activity);
        input.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        input.setTypeface(page.regular);
        input.setTextSize(14);
        input.setTextColor(page.primary);
        input.setHintTextColor(page.secondary);
        input.setHint(DiscordRpcStrings.text(activity, "paste_token_hint"));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);
        input.setBackground(page.round(page.cardFill, 10));
        input.setPadding(page.dp(12), page.dp(10), page.dp(12), page.dp(10));
        content.addView(input, new LinearLayout.LayoutParams(-1, page.dp(44)));

        page.addFooterButton(DiscordRpcStrings.text(activity, "save"), true, () -> {
            final String token = input.getText().toString().trim();
            if (token.isEmpty()) return;
            UI_EXECUTOR.execute(() -> {
                String username = DiscordArtworkResolver.fetchUsername(token);
                MAIN.post(() -> {
                    if (username != null) {
                        DiscordRpcPrefs.setToken(activity, token);
                        DiscordRpcPrefs.setUsername(activity, username);
                        Toast.makeText(activity,
                                DiscordRpcStrings.text(activity, "login_success", username),
                                Toast.LENGTH_SHORT).show();
                        page.dismiss();
                        if (onSignedIn != null) onSignedIn.run();
                    } else {
                        Toast.makeText(activity,
                                DiscordRpcStrings.text(activity, "login_invalid_token"),
                                Toast.LENGTH_SHORT).show();
                    }
                });
            });
        });
    }

    private static String describeStatus(Context ctx, DiscordGatewayClient.Status status, boolean signedIn) {
        if (!signedIn) return DiscordRpcStrings.text(ctx, "status_signed_out");
        switch (status) {
            case CONNECTED: return DiscordRpcStrings.text(ctx, "status_connected");
            case CONNECTING: return DiscordRpcStrings.text(ctx, "status_connecting");
            case AUTH_ERROR: return DiscordRpcStrings.text(ctx, "status_auth_error");
            case IDLE:
            default: return DiscordRpcStrings.text(ctx, "status_idle");
        }
    }

    private interface BooleanConsumer {
        void accept(boolean value);
    }

    private static final class Page {
        final Activity activity;
        final Dialog dialog;
        final LinearLayout root;
        final int background;
        final int primary;
        final int secondary;
        final int accent;
        final int cardFill;
        final int separator;
        final int systemGray;
        final Typeface regular;
        final Typeface semibold;

        Page(Activity activity, String title) {
            this.activity = activity;
            this.background = resolveColor("background_color", 0xFF1C1C1E);
            this.primary = resolveColor("label_color", Color.WHITE);
            this.secondary = resolveColor("secondary_label_color", 0xFFAEAEB2);
            this.accent = resolveColor("key_color", 0xFFFA2D48);
            this.cardFill = resolveColor("tertiary_fill_color", 0xFF2C2C2E);
            this.separator = resolveColor("separator_color", 0x338E8E93);
            this.systemGray = resolveColor("system_gray", 0xFF8E8E93);
            this.regular = resolveFont("regular", Typeface.DEFAULT);
            this.semibold = resolveFont("semibold", Typeface.DEFAULT_BOLD);

            int themeId = DiscordRpcStrings.id(activity, "style", "AppTheme.FullScreenDialog");
            this.dialog = themeId != 0 ? new Dialog(activity, themeId) : new Dialog(activity);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

            root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(background);
            if (Build.VERSION.SDK_INT >= 29) {
                root.setForceDarkAllowed(false);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                root.setOnApplyWindowInsetsListener((view, insets) -> {
                    android.graphics.Insets safe = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime()
                    );
                    view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                    return insets;
                });
            }

            FrameLayout toolbar = new FrameLayout(activity);
            TextView heading = text(title, 17, true, primary);
            heading.setGravity(Gravity.CENTER);
            heading.setSingleLine(true);
            heading.setEllipsize(TextUtils.TruncateAt.END);
            FrameLayout.LayoutParams headingParams = new FrameLayout.LayoutParams(-1, -1);
            headingParams.setMargins(dp(56), 0, dp(56), 0);
            toolbar.addView(heading, headingParams);

            ImageButton back = new ImageButton(activity);
            int backIcon = DiscordRpcStrings.id(activity, "drawable", "sf_chevron_backward_monochrome_medium_medium");
            if (backIcon != 0) {
                back.setImageResource(backIcon);
                back.setImageTintList(ColorStateList.valueOf(accent));
            }
            back.setBackground(ripple(null));
            back.setContentDescription(DiscordRpcStrings.text(activity, "back"));
            back.setOnClickListener(v -> dismiss());
            toolbar.addView(back, new FrameLayout.LayoutParams(dp(52), -1, Gravity.START));
            root.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(52)));
            root.addView(separator(), new LinearLayout.LayoutParams(-1, 1));

            dialog.setContentView(root);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(background));
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR);
                if (Build.VERSION.SDK_INT >= 30) {
                    window.setDecorFitsSystemWindows(false);
                }
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
                window.setStatusBarColor(Color.TRANSPARENT);
                window.setNavigationBarColor(background);
            }
            dialog.show();
            if (window != null) {
                window.setLayout(-1, -1);
                if (Build.VERSION.SDK_INT >= 30 && window.getInsetsController() != null) {
                    boolean light = Color.luminance(background) > 0.5;
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    window.getInsetsController().setSystemBarsAppearance(light ? mask : 0, mask);
                }
            }
            root.requestApplyInsets();
        }

        boolean isShowing() {
            return dialog.isShowing();
        }

        void dismiss() {
            if (dialog.isShowing()) dialog.dismiss();
        }

        LinearLayout createScrollBody() {
            ScrollView scroll = new ScrollView(activity);
            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(20), dp(12), dp(20), dp(24));
            scroll.addView(content, new FrameLayout.LayoutParams(-1, -2));
            setBody(scroll);
            return content;
        }

        void setBody(View body) {
            root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        }

        TextView addFooterButton(String label, boolean enabled, Runnable onClick) {
            LinearLayout footer = new LinearLayout(activity);
            footer.setOrientation(LinearLayout.VERTICAL);
            footer.addView(separator(), new LinearLayout.LayoutParams(-1, 1));
            TextView btn = text(label, 15, true, Color.WHITE);
            btn.setGravity(Gravity.CENTER);
            btn.setBackground(ripple(round(accent, 10)));
            btn.setClickable(true);
            btn.setFocusable(true);
            btn.setEnabled(enabled);
            btn.setAlpha(enabled ? 1f : 0.45f);
            btn.setOnClickListener(v -> onClick.run());
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(50));
            p.setMargins(dp(20), dp(12), dp(20), dp(12));
            footer.addView(btn, p);
            root.addView(footer, new LinearLayout.LayoutParams(-1, -2));
            return btn;
        }

        LinearLayout card() {
            LinearLayout ll = new LinearLayout(activity);
            ll.setOrientation(LinearLayout.VERTICAL);
            ll.setBackground(round(cardFill, 12));
            ll.setPadding(dp(16), dp(12), dp(16), dp(12));
            return ll;
        }

        LinearLayout.LayoutParams cardParams() {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(8), 0, dp(4));
            return lp;
        }

        LinearLayout.LayoutParams sepParams() {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
            lp.setMargins(0, dp(10), 0, dp(10));
            return lp;
        }

        TextView sectionHeader(String label) {
            TextView tv = text(label, 13, true, secondary);
            tv.setPadding(dp(4), dp(16), dp(4), dp(4));
            return tv;
        }

        void addSwitchRow(LinearLayout parent, String title, String summary, boolean checked, BooleanConsumer onChanged) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout labels = new LinearLayout(activity);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(title, 15, false, primary));
            if (summary != null && !summary.isEmpty()) {
                TextView sum = text(summary, 12, false, secondary);
                sum.setPadding(0, dp(3), dp(12), 0);
                sum.setLineSpacing(dp(2), 1f);
                labels.addView(sum);
            }
            row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));

            Switch sw = new Switch(activity);
            sw.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            sw.setChecked(checked);
            sw.setThumbTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{accent, systemGray}
            ));
            sw.setOnCheckedChangeListener((buttonView, isChecked) -> onChanged.accept(isChecked));
            row.addView(sw);
            row.setOnClickListener(v -> sw.toggle());
            parent.addView(row);
        }

        void addActionRow(LinearLayout parent, String title, int color, Runnable onClick) {
            TextView tv = text(title, 15, true, color);
            tv.setPadding(0, dp(6), 0, dp(6));
            tv.setBackground(ripple(null));
            tv.setClickable(true);
            tv.setFocusable(true);
            tv.setOnClickListener(v -> onClick.run());
            parent.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }

        TextView text(String value, int sp, boolean bold, int color) {
            TextView tv = new TextView(activity);
            tv.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            tv.setText(value);
            tv.setTextSize(sp);
            tv.setTextColor(color);
            tv.setTypeface(bold ? semibold : regular);
            tv.setIncludeFontPadding(false);
            return tv;
        }

        View separator() {
            View v = new View(activity);
            v.setBackgroundColor(separator);
            return v;
        }

        GradientDrawable round(int color, int radiusDp) {
            GradientDrawable d = new GradientDrawable();
            d.setColor(color);
            d.setCornerRadius(dp(radiusDp));
            return d;
        }

        RippleDrawable ripple(Drawable content) {
            return new RippleDrawable(
                    ColorStateList.valueOf((primary & 0x00FFFFFF) | 0x18000000),
                    content,
                    new ColorDrawable(Color.WHITE)
            );
        }

        int dp(int value) {
            return Math.round(value * activity.getResources().getDisplayMetrics().density);
        }

        private int resolveColor(String name, int fallback) {
            int resId = DiscordRpcStrings.id(activity, "color", name);
            if (resId == 0) return fallback;
            try {
                return activity.getColor(resId);
            } catch (RuntimeException ignored) {
                return fallback;
            }
        }

        private Typeface resolveFont(String name, Typeface fallback) {
            int resId = DiscordRpcStrings.id(activity, "font", name);
            if (resId == 0) return fallback;
            try {
                return activity.getResources().getFont(resId);
            } catch (RuntimeException ignored) {
                return fallback;
            }
        }
    }
}
