package com.book.mask.util;

import android.util.Log;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public class ContentUtils {
    private static final String TAG = "ContentUtils";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int GET_READ_TIMEOUT_MS = 10_000;
    private static final int POST_READ_TIMEOUT_MS = 15_000;
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;
    private static final int MAX_ERROR_PREVIEW_BYTES = 2 * 1024;

    /**
     * 通用POST请求方法
     * @param urlString 请求地址
     * @param bodyJson 请求体（JSON字符串，可为null）
     * @param headers 请求头（可为null）
     * @return 响应内容字符串
     */
    public static String doHttpPost(String urlString, String bodyJson, Map<String, String> headers) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(POST_READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setDoInput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    conn.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
            if (bodyJson != null) {
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bodyJson.getBytes(StandardCharsets.UTF_8));
                }
            }
            int responseCode = conn.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                String errorPreview = "";
                InputStream errorStream = conn.getErrorStream();
                if (errorStream != null) {
                    try {
                        errorPreview = readStreamBounded(errorStream, MAX_ERROR_PREVIEW_BYTES);
                    } catch (IOException ignored) {
                        // 读取错误响应体失败不应遮蔽原始 HTTP 状态码
                    }
                }
                throw new IOException("HTTP POST 请求失败，状态码: " + responseCode
                        + (errorPreview.isEmpty() ? "" : ", 响应: " + errorPreview));
            }
            return readStreamBounded(conn.getInputStream(), MAX_RESPONSE_BYTES);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * 通用 GET 请求方法。
     */
    public static String doHttpGet(String urlString, Map<String, String> headers) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlString).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(GET_READ_TIMEOUT_MS);
            conn.setDoInput(true);
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    conn.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
            int responseCode = conn.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                throw new IOException("HTTP 请求失败，状态码: " + responseCode);
            }
            return readStreamBounded(conn.getInputStream(), MAX_RESPONSE_BYTES);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readStreamBounded(InputStream stream, int maxBytes) throws IOException {
        if (stream == null) {
            return "";
        }
        try (InputStream in = stream;
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("响应体超过大小限制: " + maxBytes + " bytes");
                }
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    public static String parseRespJson(String response) throws JSONException {
        if (response == null || response.trim().isEmpty()) {
            Log.w(TAG, "响应内容为空或null");
            return null;
        }
        org.json.JSONObject jsonResponse = new org.json.JSONObject(response);
        if (jsonResponse.has("status")) {
            int status = jsonResponse.getInt("status");
            if (status == 0) {
                Object rawData = jsonResponse.isNull("data") ? null : jsonResponse.opt("data");
                // /challenge 的 data 是嵌套 JSON 对象（{question, answer}），需按 JSON 文本透传；
                // 仅接受字符串会导致远程题永远解析失败，推理题一直复用同一道缓存题。
                String text;
                if (rawData instanceof String) {
                    text = (String) rawData;
                } else if (rawData instanceof org.json.JSONObject
                        || rawData instanceof org.json.JSONArray) {
                    text = rawData.toString();
                } else {
                    text = "";
                }
                if (!text.isEmpty()) {
                    return text;
                }
            } else {
                Object rawMsg = jsonResponse.isNull("msg") ? null : jsonResponse.opt("msg");
                String msg = (rawMsg instanceof String && !((String) rawMsg).isEmpty())
                        ? (String) rawMsg
                        : "未知错误";
                Log.w(TAG, "服务器返回错误状态: " + status + ", 消息: " + msg);
            }
        } else {
            Log.w(TAG, "响应中缺少status字段");
        }
        Log.w(TAG, "响应格式无效或无文字内容");
        return null;
    }
}
