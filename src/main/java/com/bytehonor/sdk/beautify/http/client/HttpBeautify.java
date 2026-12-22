package com.bytehonor.sdk.beautify.http.client;

import java.io.File;
import java.util.Map;

import com.bytehonor.sdk.beautify.http.exception.HttpBeautifyException;

/**
 * Static convenience facade backed by a shared {@link HttpBeautifyClient} using default settings.
 * For custom timeouts, User-Agent, request factory or interceptors, create an
 * {@link HttpBeautifyClient} through {@link HttpBeautifyClient#builder()}.
 */
public final class HttpBeautify {

    private HttpBeautify() {
    }

    private static final class Holder {
        private static final HttpBeautifyClient DEFAULT = HttpBeautifyClient.create();
    }

    private static HttpBeautifyClient self() {
        return Holder.DEFAULT;
    }

    public static String get(String url) throws HttpBeautifyException {
        return self().get(url);
    }

    public static String get(String url, Map<String, String> params) throws HttpBeautifyException {
        return self().get(url, params);
    }

    public static String get(String url, Map<String, String> params, Map<String, String> headers)
            throws HttpBeautifyException {
        return self().get(url, params, headers);
    }

    public static String postForm(String url, Map<String, String> params) throws HttpBeautifyException {
        return self().postForm(url, params);
    }

    public static String postForm(String url, Map<String, String> params, Map<String, String> headers)
            throws HttpBeautifyException {
        return self().postForm(url, params, headers);
    }

    public static String postJson(String url, String json) {
        return self().postJson(url, json);
    }

    public static String postJson(String url, String json, Map<String, String> headers) {
        return self().postJson(url, json, headers);
    }

    public static String postXml(String url, String xml) {
        return self().postXml(url, xml);
    }

    public static String postXml(String url, String xml, Map<String, String> headers) {
        return self().postXml(url, xml, headers);
    }

    public static String postPlain(String url, String text) {
        return self().postPlain(url, text);
    }

    public static String postPlain(String url, String text, Map<String, String> headers) {
        return self().postPlain(url, text, headers);
    }

    public static String putJson(String url, String json) {
        return self().putJson(url, json);
    }

    public static String putJson(String url, String json, Map<String, String> headers) {
        return self().putJson(url, json, headers);
    }

    public static String uploadMedia(String url, Map<String, String> params, File file)
            throws HttpBeautifyException {
        return self().uploadMedia(url, params, file);
    }

    public static String uploadPic(String url, Map<String, String> params, File file)
            throws HttpBeautifyException {
        return self().uploadPic(url, params, file);
    }

    public static String uploadFile(String url, Map<String, String> params, File file)
            throws HttpBeautifyException {
        return self().uploadFile(url, params, file);
    }

    public static String upload(String url, Map<String, String> params, File file, String fileKey)
            throws HttpBeautifyException {
        return self().upload(url, params, file, fileKey);
    }

    public static void download(String url, String filePath) {
        self().download(url, filePath);
    }

    public static void download(String url, String filePath, Map<String, String> headers) {
        self().download(url, filePath, headers);
    }
}
