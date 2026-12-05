package app.applepatches.extension.applemusic.discord;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class DiscordArtworkResolver {
    private static final int TIMEOUT_MS = 6000;

    static final class TrackAssets {
        final String discordImageAsset;
        final String trackUrl;

        TrackAssets(String discordImageAsset, String trackUrl) {
            this.discordImageAsset = discordImageAsset == null ? "" : discordImageAsset;
            this.trackUrl = trackUrl == null ? "" : trackUrl;
        }
    }

    private static final Map<String, String> EXTERNAL_ASSET_CACHE =
            Collections.synchronizedMap(new LinkedHashMap<String, String>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 128;
                }
            });

    private static final Map<String, String[]> ITUNES_CACHE =
            Collections.synchronizedMap(new LinkedHashMap<String, String[]>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String[]> eldest) {
                    return size() > 128;
                }
            });

    private DiscordArtworkResolver() {}

    static TrackAssets resolve(String token, String mediaId, String title, String artist, String directArtUri) {
        String imageUrl = (directArtUri != null && directArtUri.startsWith("https://")) ? directArtUri : "";
        String trackUrl = "";

        long adamId = parsePositiveLong(mediaId);
        if (adamId > 0L) {
            trackUrl = "https://music.apple.com/song/" + adamId;
        }

        if (imageUrl.isEmpty() || trackUrl.isEmpty()) {
            String[] itunes = lookupItunes(adamId, title, artist);
            if (itunes != null) {
                if (imageUrl.isEmpty() && itunes[0] != null) imageUrl = itunes[0];
                if (trackUrl.isEmpty() && itunes[1] != null) trackUrl = itunes[1];
            }
        }

        String discordAsset = "";
        if (!imageUrl.isEmpty() && token != null && !token.isEmpty()) {
            discordAsset = proxyExternalAsset(token, imageUrl);
        }
        return new TrackAssets(discordAsset, trackUrl);
    }

    static String fetchUsername(String token) {
        if (token == null || token.trim().isEmpty()) return null;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("https://discord.com/api/v10/users/@me").openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("Authorization", token.trim());
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) return null;
            String body = readStream(conn.getInputStream());
            JSONObject user = new JSONObject(body);
            String globalName = user.optString("global_name", "").trim();
            String username = user.optString("username", "").trim();
            if (!username.isEmpty() && !globalName.isEmpty() && !globalName.equals(username)) {
                return globalName + " (@" + username + ")";
            }
            return !username.isEmpty() ? ("@" + username) : globalName;
        } catch (IOException | JSONException ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String proxyExternalAsset(String token, String imageUrl) {
        String cached = EXTERNAL_ASSET_CACHE.get(imageUrl);
        if (cached != null) return cached;

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(
                    "https://discord.com/api/v10/applications/" + DiscordGatewayClient.APPLICATION_ID + "/external-assets")
                    .openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Authorization", token.trim());
            conn.setRequestProperty("Content-Type", "application/json");

            JSONObject body = new JSONObject();
            JSONArray urls = new JSONArray();
            urls.put(imageUrl);
            body.put("urls", urls);
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            if (conn.getResponseCode() != 200) return "";
            JSONArray arr = new JSONArray(readStream(conn.getInputStream()));
            if (arr.length() > 0) {
                JSONObject item = arr.optJSONObject(0);
                String path = item != null ? item.optString("external_asset_path", "").trim() : "";
                if (!path.isEmpty()) {
                    String formatted = path.startsWith("mp:") ? path : ("mp:" + path);
                    EXTERNAL_ASSET_CACHE.put(imageUrl, formatted);
                    return formatted;
                }
            }
        } catch (IOException | JSONException ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return "";
    }

    private static String[] lookupItunes(long adamId, String title, String artist) {
        String key = adamId > 0L ? ("id:" + adamId) : (title + "|" + artist);
        String[] cached = ITUNES_CACHE.get(key);
        if (cached != null) return cached;

        HttpURLConnection conn = null;
        try {
            String urlStr = adamId > 0L
                    ? ("https://itunes.apple.com/lookup?id=" + adamId)
                    : ("https://itunes.apple.com/search?term="
                        + URLEncoder.encode((title + " " + artist).trim(), "UTF-8")
                        + "&entity=song&limit=1");
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            if (conn.getResponseCode() != 200) return null;
            JSONObject root = new JSONObject(readStream(conn.getInputStream()));
            JSONArray results = root.optJSONArray("results");
            if (results != null && results.length() > 0) {
                JSONObject first = results.optJSONObject(0);
                if (first != null) {
                    String art = first.optString("artworkUrl100", "").trim();
                    if (!art.isEmpty()) {
                        art = art.replace("100x100bb", "600x600bb");
                    }
                    String trackViewUrl = first.optString("trackViewUrl", "").trim();
                    String[] val = new String[]{art, trackViewUrl};
                    ITUNES_CACHE.put(key, val);
                    return val;
                }
            }
        } catch (IOException | JSONException ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static long parsePositiveLong(String s) {
        if (s == null || s.trim().isEmpty()) return -1L;
        try {
            long val = Long.parseLong(s.trim());
            return val > 0L ? val : -1L;
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    private static String readStream(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = stream.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
