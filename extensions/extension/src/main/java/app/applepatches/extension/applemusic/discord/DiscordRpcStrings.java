package app.applepatches.extension.applemusic.discord;

import android.content.Context;

import java.util.concurrent.ConcurrentHashMap;

final class DiscordRpcStrings {
    private static final ConcurrentHashMap<String, Integer> ID_CACHE = new ConcurrentHashMap<>();

    private DiscordRpcStrings() {}

    static int id(Context context, String type, String name) {
        if (context == null || type == null || name == null) return 0;
        String key = type + ':' + name;
        Integer cached = ID_CACHE.get(key);
        if (cached != null) return cached;
        int resolved = context.getResources().getIdentifier(name, type, context.getPackageName());
        ID_CACHE.putIfAbsent(key, resolved);
        return resolved;
    }

    static String text(Context context, String key, Object... args) {
        if (context == null) return key;
        int resId = id(context, "string", "applepatches_discord_" + key);
        if (resId == 0) {
            return key;
        }
        try {
            return args.length == 0 ? context.getString(resId) : context.getString(resId, args);
        } catch (RuntimeException ignored) {
            return key;
        }
    }
}
