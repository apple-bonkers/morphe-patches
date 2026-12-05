package app.applepatches.extension.applemusic.lyrics;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Pattern;

final class LrcRedApiClient {
    static final String BASE_URL = "https://lrc.red";
    static final String USER_AGENT = LrclibApiClient.USER_AGENT;
    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final long MIN_REQUEST_INTERVAL_MS = 250L;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final Pattern VALID_ISRC = Pattern.compile("^[A-Za-z0-9]{1,32}$");
    private static final Pattern SYNCED_LRC_TAG = Pattern.compile("\\[\\d{1,3}:\\d{2}(?:[:.]\\d{1,3})?\\]");

    private static final Object THROTTLE_LOCK = new Object();
    private static long lastRequestFinishedAtMs = 0L;
    private static volatile long retryNotBeforeMs = 0L;
    private static final Random RANDOM = new Random();

    private static final class HttpResult {
        final int statusCode;
        final String contentType;
        final String body;

        HttpResult(int statusCode, String contentType, String body) {
            this.statusCode = statusCode;
            this.contentType = contentType == null ? "" : contentType;
            this.body = body == null ? "" : body;
        }

        boolean isJson() {
            return contentType.toLowerCase(Locale.ROOT).contains("application/json");
        }
    }

    private LrcRedApiClient() {}

    static boolean isRateLimitedNow() {
        return System.currentTimeMillis() < retryNotBeforeMs;
    }

    static boolean isValidIsrc(String isrc) {
        return isrc != null && VALID_ISRC.matcher(isrc.trim()).matches();
    }

    static String resolveSafeFileUrl(String rawUrl) {
        if (rawUrl == null) return null;
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.startsWith("/")) {
            return BASE_URL + trimmed;
        }
        if (trimmed.startsWith(BASE_URL + "/")) {
            return trimmed;
        }
        return null;
    }

    static List<LrclibModels.SearchSummary> search(String query) throws IOException {
        if (isBlank(query)) return Collections.emptyList();
        String url = BASE_URL + "/search.json?q=" + encode(query.trim());
        HttpResult res = executeGet(url, "application/json");
        if (res.statusCode == 404) return Collections.emptyList();
        if (res.statusCode != 200 || !res.isJson()) {
            throw new IOException("lrc.red /search.json status=" + res.statusCode);
        }
        return parseSearchHits(res.body);
    }

    static List<LrclibModels.SearchSummary> parseSearchHits(String body) throws IOException {
        if (isBlank(body)) return Collections.emptyList();
        try {
            JSONObject root = new JSONObject(body);
            JSONArray hits = root.optJSONArray("hits");
            if (hits == null) return Collections.emptyList();
            List<LrclibModels.SearchSummary> out = new ArrayList<>(hits.length());
            for (int i = 0; i < hits.length(); i++) {
                JSONObject item = hits.optJSONObject(i);
                LrclibModels.SearchSummary summary = LrclibModels.SearchSummary.fromLrcRedHit(item);
                if (summary != null) out.add(summary);
            }
            return out;
        } catch (JSONException e) {
            throw new IOException("Invalid JSON from lrc.red /search.json", e);
        }
    }

    static LrclibModels.LyricsRecord getByIsrc(String isrc) throws IOException {
        if (!isValidIsrc(isrc)) return null;
        String normalizedIsrc = isrc.trim();
        HttpResult metaRes = executeGet(BASE_URL + "/s/" + normalizedIsrc + ".json", "application/json");
        if (metaRes.statusCode == 404) return null;
        if (metaRes.statusCode != 200 || !metaRes.isJson()) {
            throw new IOException("lrc.red /s/" + normalizedIsrc + ".json status=" + metaRes.statusCode);
        }

        JSONObject meta;
        try {
            meta = new JSONObject(metaRes.body);
        } catch (JSONException e) {
            throw new IOException("Invalid JSON from lrc.red /s/" + normalizedIsrc + ".json", e);
        }

        String resolvedIsrc = LrclibModels.optNullableString(meta, "isrc");
        if (resolvedIsrc == null) resolvedIsrc = normalizedIsrc;
        String title = LrclibModels.optNullableString(meta, "title");
        String artist = LrclibModels.optNullableString(meta, "artist");
        String album = LrclibModels.optNullableString(meta, "album");
        double duration = meta.optDouble("duration", 0.0);
        String sync = LrclibModels.optNullableString(meta, "sync");
        JSONObject files = meta.optJSONObject("files");
        if (files == null) return null;

        String lyricsfileUrl = resolveSafeFileUrl(LrclibModels.optNullableString(files, "lyricsfile"));
        String lrcUrl = resolveSafeFileUrl(LrclibModels.optNullableString(files, "lrc"));
        String ttmlUrl = resolveSafeFileUrl(LrclibModels.optNullableString(files, "ttml"));

        String lyricsfile = null;
        String syncedLyrics = null;
        String plainLyrics = null;
        String ttml = null;

        if (lyricsfileUrl != null) {
            lyricsfile = fetchTextPayload(lyricsfileUrl);
        }
        if (isBlank(lyricsfile) && lrcUrl != null) {
            String lrcBody = fetchTextPayload(lrcUrl);
            if (!isBlank(lrcBody)) {
                if (!"none".equalsIgnoreCase(sync) && SYNCED_LRC_TAG.matcher(lrcBody).find()) {
                    syncedLyrics = lrcBody;
                } else {
                    plainLyrics = lrcBody;
                }
            }
        }
        if (isBlank(lyricsfile) && isBlank(syncedLyrics) && isBlank(plainLyrics) && ttmlUrl != null) {
            ttml = fetchTextPayload(ttmlUrl);
        }

        if (isBlank(lyricsfile) && isBlank(syncedLyrics) && isBlank(plainLyrics) && isBlank(ttml)) {
            return null;
        }

        boolean hasWordSync = "word".equalsIgnoreCase(sync);
        return new LrclibModels.LyricsRecord(
                -1L,
                title != null ? title : "",
                artist != null ? artist : "",
                album != null ? album : "",
                duration,
                false,
                hasWordSync,
                plainLyrics,
                syncedLyrics,
                lyricsfile,
                LrclibModels.OnlineProvider.LRC_RED,
                resolvedIsrc,
                ttml
        );
    }

    static LrclibModels.LyricsRecord resolveAutoMatch(
            LrclibModels.TrackQuery query,
            boolean requireSynced,
            boolean preferWordSync,
            boolean allowPlain) throws IOException {
        if (query == null || isBlank(query.title)) return null;

        if (isValidIsrc(query.isrc)) {
            try {
                LrclibModels.LyricsRecord exact = getByIsrc(query.isrc);
                if (isAcceptable(exact, requireSynced, allowPlain)) {
                    return exact;
                }
            } catch (LrclibApiClient.RateLimitException e) {
                throw e;
            } catch (IOException ignored) {
                // Fall back to search
            }
        }

        String primaryArtist = LrclibMatcher.primaryArtist(query.artist);
        String q1 = isBlank(primaryArtist) ? query.title : (query.title + " " + primaryArtist);
        List<LrclibModels.SearchSummary> hits = search(q1);
        LrclibModels.SearchSummary best = LrclibMatcher.pickBest(query, hits, false, preferWordSync, true);

        if (best == null) {
            String cleanedTitle = LrclibMatcher.stripEditions(query.title);
            String q2 = isBlank(primaryArtist) ? cleanedTitle : (cleanedTitle + " " + primaryArtist);
            if (!cleanedTitle.isEmpty() && !q2.equalsIgnoreCase(q1)) {
                List<LrclibModels.SearchSummary> retry = search(q2);
                best = LrclibMatcher.pickBest(query, retry, false, preferWordSync, true);
            }
        }

        if (best != null && isValidIsrc(best.externalId)) {
            LrclibModels.LyricsRecord rec = getByIsrc(best.externalId);
            if (isAcceptable(rec, requireSynced, allowPlain)) {
                return rec;
            }
        }
        return null;
    }

    private static boolean isAcceptable(
            LrclibModels.LyricsRecord record,
            boolean requireSynced,
            boolean allowPlain) {
        if (record == null || !record.hasAnyLyrics()) return false;
        LrclibParser.PreparedRecord prepared = LrclibParser.prepareRecord(record, 0, true, allowPlain);
        if (requireSynced) {
            return prepared.sourceType.isSynced();
        }
        return prepared.sourceType.isLrcRed();
    }

    private static String fetchTextPayload(String url) throws IOException {
        HttpResult res = executeGet(url, "text/plain, text/yaml, application/ttml+xml, application/xml, */*");
        if (res.statusCode == 404) return null;
        if (res.statusCode != 200 || isBlank(res.body)) {
            return null;
        }
        return res.body;
    }

    private static HttpResult executeGet(String urlString, String accept) throws IOException {
        synchronized (THROTTLE_LOCK) {
            long now = System.currentTimeMillis();
            if (now < retryNotBeforeMs) {
                throw new LrclibApiClient.RateLimitException(retryNotBeforeMs - now);
            }
            long wait = (lastRequestFinishedAtMs + MIN_REQUEST_INTERVAL_MS) - now;
            if (wait > 0L) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while waiting for lrc.red request slot", e);
                }
            }
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urlString).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setRequestProperty("User-Agent", USER_AGENT);
                conn.setRequestProperty("X-Client-ID", USER_AGENT);
                conn.setRequestProperty("Accept", accept);

                int code = conn.getResponseCode();
                String contentType = conn.getContentType();
                String retryAfter = conn.getHeaderField("Retry-After");

                if (code == 429 || code == 503) {
                    long backoffMs = LrclibMatcher.parseRetryAfterMillis(retryAfter, RANDOM.nextDouble());
                    retryNotBeforeMs = System.currentTimeMillis() + backoffMs;
                    throw new LrclibApiClient.RateLimitException(backoffMs);
                }

                InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                String body = readStream(stream);
                return new HttpResult(code, contentType, body);
            } finally {
                lastRequestFinishedAtMs = System.currentTimeMillis();
                if (conn != null) conn.disconnect();
            }
        }
    }

    private static String readStream(InputStream stream) throws IOException {
        if (stream == null) return "";
        try (InputStream in = stream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                if (out.size() > MAX_RESPONSE_BYTES) {
                    throw new IOException("lrc.red response exceeded 2MB safety cap");
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new AssertionError("UTF-8 unavailable", e);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
