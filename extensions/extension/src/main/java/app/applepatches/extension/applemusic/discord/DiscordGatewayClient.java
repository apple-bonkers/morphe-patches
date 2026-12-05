package app.applepatches.extension.applemusic.discord;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

final class DiscordGatewayClient {
    static final String APPLICATION_ID = "962450539040088124";
    private static final String GATEWAY_HOST = "gateway.discord.gg";
    private static final int GATEWAY_PORT = 443;
    private static final String GATEWAY_PATH = "/?v=10&encoding=json";

    enum Status {
        IDLE,
        CONNECTING,
        CONNECTED,
        AUTH_ERROR
    }

    static final class PresenceData {
        final String title;
        final String artist;
        final String album;
        final long durationMs;
        final long positionMs;
        final boolean isPlaying;
        final String largeImageAsset;
        final String trackUrl;

        PresenceData(
                String title,
                String artist,
                String album,
                long durationMs,
                long positionMs,
                boolean isPlaying,
                String largeImageAsset,
                String trackUrl) {
            this.title = title == null ? "" : title.trim();
            this.artist = artist == null ? "" : artist.trim();
            this.album = album == null ? "" : album.trim();
            this.durationMs = Math.max(0L, durationMs);
            this.positionMs = Math.max(0L, positionMs);
            this.isPlaying = isPlaying;
            this.largeImageAsset = largeImageAsset == null ? "" : largeImageAsset.trim();
            this.trackUrl = trackUrl == null ? "" : trackUrl.trim();
        }
    }

    static final class Options {
        final boolean clearOnPause;
        final boolean showArtwork;
        final boolean showTimestamps;
        final boolean showAlbum;
        final boolean showButton;

        Options(
                boolean clearOnPause,
                boolean showArtwork,
                boolean showTimestamps,
                boolean showAlbum,
                boolean showButton) {
            this.clearOnPause = clearOnPause;
            this.showArtwork = showArtwork;
            this.showTimestamps = showTimestamps;
            this.showAlbum = showAlbum;
            this.showButton = showButton;
        }
    }

    interface StatusListener {
        void onStatusChanged(Status status);
    }

    private final Object lock = new Object();
    private final SecureRandom random = new SecureRandom();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ApplepatchesDiscordGw");
        t.setDaemon(true);
        return t;
    });

    private volatile Status status = Status.IDLE;
    private volatile StatusListener statusListener;
    private volatile String activeToken = "";
    private volatile PresenceData pendingPresence;
    private volatile Options pendingOptions = new Options(true, true, true, true, true);

    private SSLSocket socket;
    private InputStream in;
    private OutputStream out;
    private Thread readerThread;
    private ScheduledFuture<?> heartbeatTask;
    private ScheduledFuture<?> reconnectTask;
    private boolean connecting;
    private volatile Integer lastSequence;
    private volatile boolean closing;

    void setStatusListener(StatusListener listener) {
        this.statusListener = listener;
    }

    Status getStatus() {
        return status;
    }

    void updatePresence(String token, PresenceData data, Options options) {
        String cleanToken = token == null ? "" : token.trim();
        if (cleanToken.isEmpty()) {
            disconnect();
            return;
        }
        synchronized (lock) {
            boolean tokenChanged = !cleanToken.equals(activeToken);
            activeToken = cleanToken;
            pendingPresence = data;
            pendingOptions = options != null ? options : new Options(true, true, true, true, true);
            if (tokenChanged) {
                cancelReconnectLocked();
                closeSocketQuietly();
                connecting = false;
            }
            if (status == Status.AUTH_ERROR && !tokenChanged) {
                return;
            }
            if (!connecting && (socket == null || socket.isClosed())) {
                connectLocked();
            } else if (status == Status.CONNECTED) {
                scheduleSendPresenceLocked();
            }
        }
    }

    void clearPresence() {
        synchronized (lock) {
            pendingPresence = null;
            if (socket != null && !socket.isClosed() && status == Status.CONNECTED) {
                scheduleSendPresenceLocked();
            }
        }
    }

    void disconnect() {
        synchronized (lock) {
            activeToken = "";
            pendingPresence = null;
            connecting = false;
            cancelReconnectLocked();
            closeSocketQuietly();
            setStatus(Status.IDLE);
        }
    }

    private void connectLocked() {
        if (activeToken.isEmpty() || connecting) return;
        cancelReconnectLocked();
        closing = false;
        connecting = true;
        setStatus(Status.CONNECTING);
        final String connectToken = activeToken;
        readerThread = new Thread(() -> runConnectionLoop(connectToken), "ApplepatchesDiscordReader");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void cancelReconnectLocked() {
        if (reconnectTask != null) {
            reconnectTask.cancel(false);
            reconnectTask = null;
        }
    }

    private void scheduleReconnectLocked(final String expectedToken) {
        if (expectedToken == null || expectedToken.isEmpty() || !expectedToken.equals(activeToken)) return;
        if (status == Status.AUTH_ERROR || pendingPresence == null) return;
        cancelReconnectLocked();
        reconnectTask = scheduler.schedule(() -> {
            synchronized (lock) {
                reconnectTask = null;
                if (!expectedToken.equals(activeToken) || status == Status.AUTH_ERROR || pendingPresence == null) {
                    return;
                }
                if (!connecting && (socket == null || socket.isClosed())) {
                    connectLocked();
                }
            }
        }, 5L, TimeUnit.SECONDS);
    }

    private void runConnectionLoop(String token) {
        SSLSocket s = null;
        boolean shouldReconnect = false;
        try {
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            s = (SSLSocket) factory.createSocket(GATEWAY_HOST, GATEWAY_PORT);
            s.setSoTimeout(0);
            s.startHandshake();

            OutputStream os = s.getOutputStream();
            InputStream is = s.getInputStream();
            performHandshake(is, os);

            synchronized (lock) {
                if (closing || !token.equals(activeToken)) {
                    closeQuietly(s);
                    return;
                }
                this.socket = s;
                this.in = is;
                this.out = os;
            }

            ByteArrayOutputStream fragmentedMsg = null;
            int fragmentedOpcode = -1;
            final int maxMessageBytes = 32 * 1024 * 1024;

            while (!closing && token.equals(activeToken)) {
                WsFrame frame = readFrame(is);
                if (frame == null) {
                    shouldReconnect = true;
                    break;
                }
                if (frame.opcode == 0x8) {
                    int closeCode = frame.payload.length >= 2
                            ? ((frame.payload[0] & 0xFF) << 8) | (frame.payload[1] & 0xFF)
                            : 1000;
                    logW("Gateway closed with code " + closeCode, null);
                    if (closeCode == 4004) {
                        setStatus(Status.AUTH_ERROR);
                        synchronized (lock) {
                            activeToken = "";
                        }
                    } else {
                        shouldReconnect = true;
                    }
                    break;
                } else if (frame.opcode == 0x9) {
                    final byte[] pingPayload = frame.payload;
                    scheduler.execute(() -> sendRawFrame(0xA, pingPayload));
                } else if (frame.opcode == 0xA) {
                    // Pong frame, ignore.
                } else if (frame.opcode == 0x1 || frame.opcode == 0x2) {
                    if (frame.fin) {
                        fragmentedMsg = null;
                        fragmentedOpcode = -1;
                        if (frame.opcode == 0x1) {
                            handleGatewayText(new String(frame.payload, StandardCharsets.UTF_8), token);
                        }
                    } else {
                        fragmentedMsg = new ByteArrayOutputStream(Math.max(4096, frame.payload.length * 2));
                        fragmentedMsg.write(frame.payload);
                        fragmentedOpcode = frame.opcode;
                    }
                } else if (frame.opcode == 0x0 && fragmentedMsg != null) {
                    if (fragmentedMsg.size() + frame.payload.length > maxMessageBytes) {
                        throw new IOException("Fragmented WebSocket message too large");
                    }
                    fragmentedMsg.write(frame.payload);
                    if (frame.fin) {
                        byte[] complete = fragmentedMsg.toByteArray();
                        int op = fragmentedOpcode;
                        fragmentedMsg = null;
                        fragmentedOpcode = -1;
                        if (op == 0x1) {
                            handleGatewayText(new String(complete, StandardCharsets.UTF_8), token);
                        }
                    }
                }
            }
        } catch (IOException e) {
            logW("Gateway connection loop ended: " + e.getMessage(), e);
            shouldReconnect = true;
        } finally {
            synchronized (lock) {
                connecting = false;
                if (this.socket == s) {
                    closeSocketQuietly();
                    if (status != Status.AUTH_ERROR) {
                        setStatus(Status.IDLE);
                        if (shouldReconnect) {
                            scheduleReconnectLocked(token);
                        }
                    }
                } else {
                    closeQuietly(s);
                    if (this.socket == null && status != Status.AUTH_ERROR) {
                        setStatus(Status.IDLE);
                        if (shouldReconnect) {
                            scheduleReconnectLocked(token);
                        }
                    }
                }
            }
        }
    }

    private void handleGatewayText(String text, String token) {
        try {
            JSONObject msg = new JSONObject(text);
            int op = msg.optInt("op", -1);
            if (!msg.isNull("s")) {
                lastSequence = msg.optInt("s");
            }
            if (op == 10) {
                JSONObject d = msg.optJSONObject("d");
                long intervalMs = d != null ? d.optLong("heartbeat_interval", 41250L) : 41250L;
                startHeartbeat(intervalMs);
                sendIdentify(token);
            } else if (op == 0) {
                String t = msg.optString("t", "");
                if ("READY".equals(t)) {
                    setStatus(Status.CONNECTED);
                    synchronized (lock) {
                        scheduleSendPresenceLocked();
                    }
                }
            } else if (op == 1) {
                scheduler.execute(this::sendHeartbeat);
            } else if (op == 7 || op == 9) {
                synchronized (lock) {
                    closeSocketQuietly();
                }
            }
        } catch (JSONException e) {
            logW("Failed to parse gateway JSON", e);
        }
    }

    private void startHeartbeat(long intervalMs) {
        synchronized (lock) {
            if (heartbeatTask != null) {
                heartbeatTask.cancel(false);
            }
            long period = Math.max(5000L, intervalMs);
            heartbeatTask = scheduler.scheduleAtFixedRate(this::sendHeartbeat, period / 2L, period, TimeUnit.MILLISECONDS);
        }
    }

    private void sendHeartbeat() {
        try {
            JSONObject payload = new JSONObject();
            payload.put("op", 1);
            payload.put("d", lastSequence != null ? lastSequence : JSONObject.NULL);
            sendJson(payload.toString());
        } catch (JSONException ignored) {
        }
    }

    private void sendIdentify(String token) {
        try {
            JSONObject props = new JSONObject();
            props.put("os", "Android");
            props.put("browser", "Discord Android");
            props.put("device", "Apple Music");

            JSONObject d = new JSONObject();
            d.put("token", token);
            d.put("capabilities", 65);
            d.put("compress", false);
            d.put("properties", props);

            JSONObject payload = new JSONObject();
            payload.put("op", 2);
            payload.put("d", d);
            final String json = payload.toString();
            scheduler.execute(() -> sendJson(json));
        } catch (JSONException e) {
            logW("Failed to build IDENTIFY payload", e);
        }
    }

    private void scheduleSendPresenceLocked() {
        final PresenceData data = pendingPresence;
        final Options opts = pendingOptions;
        scheduler.execute(() -> {
            try {
                JSONObject payload = buildPresenceJson(data, opts, System.currentTimeMillis());
                sendJson(payload.toString());
            } catch (JSONException e) {
                logW("Failed to build presence payload", e);
            }
        });
    }

    private void sendJson(String json) {
        sendRawFrame(0x1, json.getBytes(StandardCharsets.UTF_8));
    }

    private void sendRawFrame(int opcode, byte[] payload) {
        synchronized (lock) {
            if (out == null) return;
            try {
                writeFrame(out, opcode, payload);
            } catch (IOException e) {
                logW("Failed to send gateway frame: " + e.getMessage(), e);
                closeSocketQuietly();
            }
        }
    }

    static JSONObject buildPresenceJson(PresenceData data, Options options, long nowMs) throws JSONException {
        Options opts = options != null ? options : new Options(true, true, true, true, true);
        JSONArray activities = new JSONArray();

        if (data != null && !data.title.isEmpty() && (data.isPlaying || !opts.clearOnPause)) {
            JSONObject activity = new JSONObject();
            activity.put("name", "Apple Music");
            activity.put("type", 2);
            activity.put("application_id", APPLICATION_ID);
            activity.put("details", data.title);

            if (!data.artist.isEmpty()) {
                activity.put("state", data.isPlaying ? data.artist : (data.artist + " (Paused)"));
            } else if (!data.isPlaying) {
                activity.put("state", "Paused");
            }

            if (opts.showTimestamps && data.isPlaying && data.durationMs > 0L) {
                long start = nowMs - Math.max(0L, data.positionMs);
                long end = start + data.durationMs;
                JSONObject ts = new JSONObject();
                ts.put("start", start);
                ts.put("end", end);
                activity.put("timestamps", ts);
            }

            JSONObject assets = new JSONObject();
            if (opts.showArtwork && !data.largeImageAsset.isEmpty()) {
                assets.put("large_image", data.largeImageAsset);
            }
            if (opts.showAlbum && !data.album.isEmpty()) {
                assets.put("large_text", data.album);
            }
            if (assets.length() > 0) {
                activity.put("assets", assets);
            }

            if (opts.showButton && !data.trackUrl.isEmpty()) {
                JSONArray buttons = new JSONArray();
                buttons.put("Listen on Apple Music");
                activity.put("buttons", buttons);

                JSONArray buttonUrls = new JSONArray();
                buttonUrls.put(data.trackUrl);
                JSONObject metadata = new JSONObject();
                metadata.put("button_urls", buttonUrls);
                activity.put("metadata", metadata);
            }

            activities.put(activity);
        }

        JSONObject d = new JSONObject();
        d.put("since", nowMs);
        d.put("activities", activities);
        d.put("status", "online");
        d.put("afk", false);

        JSONObject root = new JSONObject();
        root.put("op", 3);
        root.put("d", d);
        return root;
    }

    private void performHandshake(InputStream is, OutputStream os) throws IOException {
        byte[] keyBytes = new byte[16];
        random.nextBytes(keyBytes);
        String key = Base64.getEncoder().encodeToString(keyBytes);

        String req = "GET " + GATEWAY_PATH + " HTTP/1.1\r\n"
                + "Host: " + GATEWAY_HOST + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + key + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + "User-Agent: Discord-Android/245015;RNA\r\n"
                + "\r\n";
        os.write(req.getBytes(StandardCharsets.US_ASCII));
        os.flush();

        ByteArrayOutputStream headerBuf = new ByteArrayOutputStream();
        int state = 0;
        while (state < 4) {
            int b = is.read();
            if (b == -1) throw new EOFException("EOF during WebSocket handshake");
            headerBuf.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = (b == '\r') ? 1 : 0;
            if (headerBuf.size() > 16384) throw new IOException("Handshake header too large");
        }
        String headers = new String(headerBuf.toByteArray(), StandardCharsets.US_ASCII);
        if (!headers.startsWith("HTTP/1.1 101")) {
            throw new IOException("WebSocket handshake rejected: " + headers.split("\r\n")[0]);
        }
    }

    private static final class WsFrame {
        final boolean fin;
        final int opcode;
        final byte[] payload;

        WsFrame(boolean fin, int opcode, byte[] payload) {
            this.fin = fin;
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    private WsFrame readFrame(InputStream is) throws IOException {
        int b0 = is.read();
        if (b0 == -1) return null;
        int b1 = is.read();
        if (b1 == -1) return null;

        boolean fin = (b0 & 0x80) != 0;
        int opcode = b0 & 0x0F;
        boolean masked = (b1 & 0x80) != 0;
        long len = b1 & 0x7F;
        if (len == 126) {
            int hi = is.read();
            int lo = is.read();
            if (hi == -1 || lo == -1) return null;
            len = ((hi & 0xFF) << 8) | (lo & 0xFF);
        } else if (len == 127) {
            byte[] ext = readFully(is, 8);
            len = 0;
            for (int i = 0; i < 8; i++) {
                len = (len << 8) | (ext[i] & 0xFFL);
            }
        }
        if (len < 0 || len > 16 * 1024 * 1024) {
            throw new IOException("Invalid WebSocket frame length: " + len);
        }
        byte[] mask = masked ? readFully(is, 4) : null;
        byte[] payload = readFully(is, (int) len);
        if (mask != null) {
            for (int i = 0; i < payload.length; i++) {
                payload[i] ^= mask[i % 4];
            }
        }
        return new WsFrame(fin, opcode, payload);
    }

    private void writeFrame(OutputStream os, int opcode, byte[] payload) throws IOException {
        byte[] data = payload != null ? payload : new byte[0];
        ByteArrayOutputStream frame = new ByteArrayOutputStream(data.length + 14);
        frame.write(0x80 | (opcode & 0x0F));
        int len = data.length;
        if (len <= 125) {
            frame.write(0x80 | len);
        } else if (len <= 65535) {
            frame.write(0x80 | 126);
            frame.write((len >> 8) & 0xFF);
            frame.write(len & 0xFF);
        } else {
            frame.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) {
                frame.write((int) ((len >> (i * 8)) & 0xFF));
            }
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        frame.write(mask);
        for (int i = 0; i < data.length; i++) {
            frame.write(data[i] ^ mask[i % 4]);
        }
        os.write(frame.toByteArray());
        os.flush();
    }

    private static byte[] readFully(InputStream is, int n) throws IOException {
        byte[] buf = new byte[n];
        int off = 0;
        while (off < n) {
            int r = is.read(buf, off, n - off);
            if (r == -1) throw new EOFException("Unexpected EOF");
            off += r;
        }
        return buf;
    }

    private void closeSocketQuietly() {
        closing = true;
        if (heartbeatTask != null) {
            heartbeatTask.cancel(false);
            heartbeatTask = null;
        }
        closeQuietly(socket);
        socket = null;
        in = null;
        out = null;
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void setStatus(Status next) {
        this.status = next;
        StatusListener l = this.statusListener;
        if (l != null) {
            l.onStatusChanged(next);
        }
    }

    private static void logW(String msg, Throwable t) {
        try {
            Class<?> logClass = Class.forName("android.util.Log");
            if (t != null) {
                logClass.getMethod("w", String.class, String.class, Throwable.class)
                        .invoke(null, "AppleMusicDiscordRpc", msg, t);
            } else {
                logClass.getMethod("w", String.class, String.class)
                        .invoke(null, "AppleMusicDiscordRpc", msg);
            }
        } catch (Throwable ignored) {
        }
    }
}
