package app.applepatches.extension.applemusic.automix;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.HttpsURLConnection;

final class AutoMixModelDownloader {
    private static final String TAG = "AppleMusicAutoMix";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean DOWNLOADING = new AtomicBoolean(false);
    private static final DownloadHandle NO_OP_HANDLE = () -> {};

    interface DownloadListener {
        void onProgress(long downloadedBytes, long totalBytes);
        void onSuccess();
        void onError(String reason);
        void onCancelled();
    }

    interface DownloadHandle {
        void cancel();
    }

    private AutoMixModelDownloader() {}

    static boolean hasInstalledModel(Context context) {
        if (context == null) return false;
        Context app = context.getApplicationContext();
        File base = (app != null ? app : context).getNoBackupFilesDir();
        return AutoMixModelPolicy.hasInstalledModel(base);
    }

    static boolean isDownloading() {
        return DOWNLOADING.get();
    }

    static DownloadHandle downloadModel(Context context, DownloadListener listener) {
        if (context == null) {
            if (listener != null) MAIN.post(() -> listener.onError("unavailable"));
            return NO_OP_HANDLE;
        }
        if (hasInstalledModel(context)) {
            if (listener != null) MAIN.post(listener::onSuccess);
            return NO_OP_HANDLE;
        }
        if (!DOWNLOADING.compareAndSet(false, true)) {
            return NO_OP_HANDLE;
        }

        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        final Thread worker = new Thread(() -> {
            File temp = null;
            try {
                File dir = AutoMixModelPolicy.directory(app.getNoBackupFilesDir());
                if (dir == null || (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())) {
                    throw new IOException("Vocal model storage is unavailable");
                }
                File target = new File(dir, AutoMixModelPolicy.MODEL_NAME);
                temp = File.createTempFile("model-", ".download", dir);

                downloadAndVerify(temp, cancelled, listener);

                if (cancelled.get() || Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("Model download cancelled");
                }
                if (!temp.renameTo(target)) {
                    if (target.exists() && !target.delete()) {
                        throw new IOException("Could not replace existing model");
                    }
                    if (!temp.renameTo(target)) {
                        throw new IOException("Could not install the vocal model");
                    }
                }
                if (listener != null) MAIN.post(listener::onSuccess);
            } catch (InterruptedIOException e) {
                if (listener != null) MAIN.post(listener::onCancelled);
            } catch (Exception e) {
                Log.w(TAG, "AutoMix model download failed", e);
                if (cancelled.get()) {
                    if (listener != null) MAIN.post(listener::onCancelled);
                } else if (listener != null) {
                    String msg = e.getMessage() != null ? e.getMessage() : "download_failed";
                    MAIN.post(() -> listener.onError(msg));
                }
            } finally {
                if (temp != null && temp.exists() && !temp.delete()) {
                    Log.w(TAG, "Could not remove temporary model file");
                }
                DOWNLOADING.set(false);
            }
        }, "applepatches-automix-model-dl");
        worker.setDaemon(true);
        worker.start();

        return () -> {
            cancelled.set(true);
            worker.interrupt();
        };
    }

    private static void downloadAndVerify(
            File temporary, AtomicBoolean cancelled, DownloadListener listener)
            throws IOException, NoSuchAlgorithmException {
        URL url = new URL(AutoMixModelPolicy.MODEL_URL);
        for (int redirects = 0; redirects <= AutoMixModelPolicy.MAX_REDIRECTS; redirects++) {
            if (cancelled.get() || Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Model download cancelled");
            }
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(30_000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept-Encoding", "identity");
            try {
                int response = connection.getResponseCode();
                if (response == HttpsURLConnection.HTTP_OK) {
                    try (InputStream input = connection.getInputStream();
                         FileOutputStream output = new FileOutputStream(temporary)) {
                        streamAndVerify(input, output, cancelled, listener);
                        output.getFD().sync();
                        return;
                    }
                }
                if (response != 301 && response != 302 && response != 303 && response != 307 && response != 308) {
                    throw new IOException("HTTP " + response);
                }
                String location = connection.getHeaderField("Location");
                if (location == null) throw new IOException("Missing redirect location");
                url = new URL(url, location);
                if (!AutoMixModelPolicy.isAllowedRedirectUrl(
                        url.getProtocol(), url.getHost(), url.getUserInfo())) {
                    throw new IOException("Unexpected redirect host");
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    private static void streamAndVerify(
            InputStream input, FileOutputStream output, AtomicBoolean cancelled, DownloadListener listener)
            throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[64 * 1024];
        long bytes = 0L;
        long lastNotifyMs = 0L;
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (cancelled.get() || Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Model download cancelled");
            }
            bytes += count;
            if (bytes > AutoMixModelPolicy.MODEL_BYTES) {
                throw new IOException("Model exceeded expected size");
            }
            digest.update(buffer, 0, count);
            output.write(buffer, 0, count);

            long now = SystemClock.elapsedRealtime();
            if (listener != null && (now - lastNotifyMs >= 100L || bytes == AutoMixModelPolicy.MODEL_BYTES)) {
                lastNotifyMs = now;
                final long progressBytes = bytes;
                MAIN.post(() -> listener.onProgress(progressBytes, AutoMixModelPolicy.MODEL_BYTES));
            }
        }

        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) {
            hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
            hex.append(Character.forDigit(value & 0x0f, 16));
        }
        if (bytes != AutoMixModelPolicy.MODEL_BYTES || !AutoMixModelPolicy.MODEL_SHA256.contentEquals(hex)) {
            throw new IOException("Model failed size or SHA-256 verification");
        }
    }
}
