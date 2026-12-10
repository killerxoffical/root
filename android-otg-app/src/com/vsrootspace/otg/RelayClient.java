package com.vsrootspace.otg;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * HTTP/HTTPS client connecting Host Phone to VS ROOT SPACE Live Relay Server.
 */
public final class RelayClient {
    public static final class SessionInfo {
        public final String sessionId;
        public final String secret;
        public final String verdict;
        public final String mode;
        public final String headlineBn;
        public final String headlineEn;

        SessionInfo(String sessionId, String secret, String verdict, String mode, String headlineBn, String headlineEn) {
            this.sessionId = sessionId;
            this.secret = secret;
            this.verdict = verdict;
            this.mode = mode;
            this.headlineBn = headlineBn;
            this.headlineEn = headlineEn;
        }
    }

    public static final class PayloadDownload {
        public final HttpURLConnection conn;
        public final InputStream stream;
        public final long length;

        PayloadDownload(HttpURLConnection conn, InputStream stream, long length) {
            this.conn = conn;
            this.stream = stream;
            this.length = length;
        }

        public void close() {
            try { stream.close(); } catch (Exception ignored) {}
            try { conn.disconnect(); } catch (Exception ignored) {}
        }
    }

    private final String baseUrl;

    public RelayClient(String rawBaseUrl) {
        String clean = rawBaseUrl.trim();
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        this.baseUrl = clean;
    }

    public SessionInfo syncSession(String existingId, String existingSecret, String mode, JSONObject deviceInfo) throws Exception {
        JSONObject body = new JSONObject();
        if (existingId != null && existingSecret != null) {
            body.put("sessionId", existingId);
            body.put("secret", existingSecret);
        }
        body.put("connectionMode", mode);
        body.put("deviceInfo", deviceInfo);

        JSONObject res = postJson("/api/client/session", body, 45000);
        JSONObject ver = res.optJSONObject("verification");
        return new SessionInfo(
            res.getString("sessionId"),
            res.getString("secret"),
            ver != null ? ver.optString("verdict", "") : "",
            ver != null ? ver.optString("mode", "") : "",
            ver != null ? ver.optString("headlineBn", "") : "",
            ver != null ? ver.optString("headlineEn", "") : ""
        );
    }

    public JSONObject pollCommand(String sessionId, String secret) throws Exception {
        String urlStr = baseUrl + "/api/client/poll?session=" + enc(sessionId) + "&secret=" + enc(secret);
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(20000);
        c.setReadTimeout(35000);
        try {
            int code = c.getResponseCode();
            String text = readStream(code < 400 ? c.getInputStream() : c.getErrorStream());
            if (code >= 400) throw new IOException("Poll HTTP " + code + ": " + text);
            return new JSONObject(text);
        } finally {
            c.disconnect();
        }
    }

    public JSONObject postEvent(
            String sessionId,
            String secret,
            String type,
            String jobId,
            boolean ok,
            int progress,
            String statusText,
            String message,
            String connMode,
            JSONObject updatedDeviceInfo
    ) throws Exception {
        JSONObject body = new JSONObject();
        body.put("sessionId", sessionId);
        body.put("secret", secret);
        body.put("type", type);
        if (jobId != null) body.put("jobId", jobId);
        body.put("ok", ok);
        if (progress >= 0) body.put("progress", progress);
        if (statusText != null) body.put("statusText", statusText);
        if (message != null) body.put("message", message);
        if (connMode != null) body.put("connectionMode", connMode);
        if (updatedDeviceInfo != null) body.put("deviceInfo", updatedDeviceInfo);
        return postJson("/api/client/event", body, 45000);
    }

    public PayloadDownload openPayload(String sessionId, String secret, String payloadId) throws IOException {
        String urlStr = baseUrl + "/api/client/payload?session=" + enc(sessionId)
            + "&secret=" + enc(secret)
            + "&payloadId=" + enc(payloadId);
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        int code = c.getResponseCode();
        if (code >= 400) {
            String err = readStream(c.getErrorStream());
            c.disconnect();
            throw new IOException("Payload HTTP " + code + ": " + err);
        }
        long len = c.getContentLengthLong();
        return new PayloadDownload(c, c.getInputStream(), len);
    }

    private JSONObject postJson(String path, JSONObject body, int timeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(baseUrl + path).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(timeoutMs);
        c.setReadTimeout(timeoutMs);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        try {
            int code = c.getResponseCode();
            String text = readStream(code < 400 ? c.getInputStream() : c.getErrorStream());
            if (code >= 400) throw new IOException("HTTP " + code + ": " + text);
            return new JSONObject(text);
        } finally {
            c.disconnect();
        }
    }

    private static String enc(String v) {
        try { return URLEncoder.encode(v, "UTF-8"); } catch (Exception e) { return v; }
    }

    private static String readStream(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int r;
        while ((r = in.read(buf)) >= 0) out.write(buf, 0, r);
        return out.toString("UTF-8");
    }
}
