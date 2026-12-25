package com.bytehonor.sdk.beautify.http.client;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.multipart.MultipartHttpMessageConverter;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import com.bytehonor.sdk.beautify.http.config.HttpBeautifyConfig;
import com.bytehonor.sdk.beautify.http.exception.HttpBeautifyException;
import com.bytehonor.sdk.beautify.http.util.HttpBeautifyUtils;

/**
 * Thread-safe HTTP client built on Spring {@link RestClient} with the JDK
 * {@link HttpClient} as default transport. Instances are immutable and safe to
 * share across threads; use {@link HttpBeautify} for static convenience methods
 * backed by a shared default instance.
 * 
 * @author lijianqiang
 */
public final class HttpBeautifyClient {

    private static final Logger LOG = LoggerFactory.getLogger(HttpBeautifyClient.class);

    private static final MediaType MEDIA_JSON = new MediaType("application", "json", StandardCharsets.UTF_8);

    private static final MediaType MEDIA_XML = new MediaType("application", "xml", StandardCharsets.UTF_8);

    private static final MediaType MEDIA_PLAIN = new MediaType("text", "plain", StandardCharsets.UTF_8);

    private static final MediaType MEDIA_FORM = new MediaType("application", "x-www-form-urlencoded",
            StandardCharsets.UTF_8);

    /**
     * 遍历异常 cause 链的最大深度，避免异常链异常时死循环。
     */
    private static final int MAX_CAUSE_DEPTH = 10;

    private final HttpBeautifyConfig config;

    private final RestClient restClient;

    private final MultipartHttpMessageConverter multipartConverter = new MultipartHttpMessageConverter();

    private HttpBeautifyClient(HttpBeautifyConfig config) {
        this.config = Objects.requireNonNull(config, "config");
        this.restClient = createRestClient(config);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static HttpBeautifyClient create() {
        return new HttpBeautifyClient(HttpBeautifyConfig.defaults());
    }

    public static HttpBeautifyClient create(HttpBeautifyConfig config) {
        return new HttpBeautifyClient(config);
    }

    public HttpBeautifyConfig config() {
        return config;
    }

    /**
     * Access the underlying thread-safe {@link RestClient} for advanced use cases.
     */
    public RestClient restClient() {
        return restClient;
    }

    private static RestClient createRestClient(HttpBeautifyConfig config) {
        RestClient.Builder builder = RestClient.builder();
        // 显式提供单一 Accept-Encoding 头。JDK HttpClient 在请求未设置该头时
        // （Spring 的 JdkClientHttpRequest 启用压缩），会追加两个独立的头值
        // gzip 与 deflate，部分服务端（如 www.szse.cn）会因此直接重置连接。
        builder.defaultHeader(HttpHeaders.ACCEPT_ENCODING, "gzip, deflate");
        ClientHttpRequestFactory requestFactory = config.getRequestFactory();
        if (requestFactory == null) {
            HttpClient httpClient = HttpClient.newBuilder().connectTimeout(config.getConnectTimeout())
                    .followRedirects(HttpClient.Redirect.NORMAL).build();
            JdkClientHttpRequestFactory jdkFactory = new JdkClientHttpRequestFactory(httpClient);
            jdkFactory.setReadTimeout(config.getReadTimeout());
            jdkFactory.enableCompression(true);
            requestFactory = jdkFactory;
        }
        builder.requestFactory(requestFactory);
        // Ensure multipart uploads work without requiring Jackson/XML converters on the
        // classpath
        builder.configureMessageConverters(clientBuilder -> clientBuilder.configureMessageConvertersList(converters -> {
            converters.removeIf(converter -> converter instanceof MultipartHttpMessageConverter);
            converters.add(0, new MultipartHttpMessageConverter());
        }));
        Consumer<RestClient.Builder> customizer = config.getRestClientCustomizer();
        if (customizer != null) {
            customizer.accept(builder);
        }
        return builder.build();
    }

    private URI buildUri(String url, Map<String, String> params) {
        Objects.requireNonNull(url, "url");
        boolean preEncoded = HttpBeautifyUtils.isPreEncoded(url);
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(preEncoded ? HttpBeautifyUtils.encodeIllegalChars(url) : url);
        if (params != null && params.isEmpty() == false) {
            for (Entry<String, String> item : params.entrySet()) {
                if (item.getKey() != null) {
                    if (preEncoded) {
                        // build(true) 不再对参数编码，这里先按查询参数规则编码一次
                        String key = UriUtils.encodeQueryParam(item.getKey(), StandardCharsets.UTF_8);
                        String value = item.getValue() == null ? null
                                : UriUtils.encodeQueryParam(item.getValue(), StandardCharsets.UTF_8);
                        builder.queryParam(key, value);
                    } else {
                        builder.queryParam(item.getKey(), item.getValue());
                    }
                }
            }
        }
        // 已编码 URL 保留原有 %XX，避免二次编码；未编码 URL 沿用自动编码
        return preEncoded ? builder.build(true).toUri()
                : builder.build().encode(StandardCharsets.UTF_8).toUri();
    }

    private void applyHeaders(RestClient.RequestHeadersSpec<?> spec, Map<String, String> headers, String accept) {
        spec.headers(httpHeaders -> {
            httpHeaders.set(HttpHeaders.USER_AGENT, config.getUserAgent());
            if (accept != null) {
                httpHeaders.set(HttpHeaders.ACCEPT, accept);
            }
            if (headers != null && headers.isEmpty() == false) {
                for (Entry<String, String> item : headers.entrySet()) {
                    if (item.getKey() != null) {
                        httpHeaders.set(item.getKey(), item.getValue());
                    }
                }
            }
        });
    }

    /**
     * 执行请求。仅当方法为幂等 GET 且命中 HTTP/2 GOAWAY 协议错误时，按配置重试。
     * <p>
     * 重试判定范围严格受限：只识别 JDK HttpClient 在 HTTP/2 连接收到 GOAWAY 帧后抛出的
     * {@code IOException}（消息以 {@code ": GOAWAY received"} 结尾）。非 2xx 状态码、
     * 超时、连接重置等其他异常一律不重试，由调用方按原有语义处理。
     * </p>
     *
     * @param specSupplier 每次尝试重新构建请求 spec，确保重试使用新请求
     */
    private String execute(String method, String url, Supplier<RestClient.RequestHeadersSpec<?>> specSupplier) {
        int maxRetries = isIdempotent(method) ? Math.max(0, config.getGoAwayRetry()) : 0;
        for (int retry = 0;; retry++) {
            try {
                String body = specSupplier.get().retrieve()
                        .onStatus((HttpStatusCode status) -> status.is2xxSuccessful() == false, (request, response) -> {
                            int statusCode = response.getStatusCode().value();
                            LOG.error("statusCode:{}, method:{}, url:{}", statusCode, method, url);
                            throw new HttpBeautifyException(String.valueOf(statusCode));
                        }).body(String.class);
                if (LOG.isDebugEnabled()) {
                    LOG.debug("{} {} -> ok", method, url);
                }
                return body == null ? "" : body;
            } catch (HttpBeautifyException e) {
                // 业务状态码等显式异常，不重试
                throw e;
            } catch (Exception e) {
                if (retry < maxRetries && isGoAwayError(e)) {
                    LOG.warn("GOAWAY received, retry {}/{}, method:{}, url:{}", retry + 1, maxRetries, method, url);
                    continue;
                }
                LOG.error("execute error, method:{}, url:{}", method, url, e);
                throw new HttpBeautifyException(e);
            }
        }
    }

    /**
     * 仅幂等 GET 请求允许 GOAWAY 重试；POST/PUT/upload 等可能产生副作用的请求不重试。
     */
    private static boolean isIdempotent(String method) {
        return "GET".equals(method);
    }

    /**
     * 判断异常是否为 JDK HttpClient 的 HTTP/2 GOAWAY 协议错误。
     * <p>
     * 只接受 cause 链中 {@link IOException} 且消息为 {@code GOAWAY received} 或
     * {@code ...: GOAWAY received} 的异常；不匹配业务异常、超时、连接重置等。
     * </p>
     */
    private static boolean isGoAwayError(Throwable error) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            if (current instanceof IOException && isGoAwayMessage(current.getMessage())) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }

    private static boolean isGoAwayMessage(String message) {
        if (message == null) {
            return false;
        }
        return "GOAWAY received".equals(message) || message.endsWith(": GOAWAY received");
    }

    /**
     * 不传递参数的 GET 请求。
     */
    public String get(String url) {
        return get(url, null, null);
    }

    /**
     * 传递参数的 GET 请求。
     */
    public String get(String url, Map<String, String> params) {
        return get(url, params, null);
    }

    /**
     * 传递参数，且传递请求头的 GET 请求。
     */
    public String get(String url, Map<String, String> params, Map<String, String> headers) {
        URI uri = buildUri(url, params);
        return execute("GET", uri.toString(), () -> {
            RestClient.RequestHeadersSpec<?> spec = restClient.get().uri(uri);
            applyHeaders(spec, headers, null);
            return spec;
        });
    }

    /**
     * 传递参数的 postForm 请求。
     */
    public String postForm(String url, Map<String, String> params) {
        return postForm(url, params, null);
    }

    /**
     * 传递参数，且传递请求头的 postForm 请求。
     */
    public String postForm(String url, Map<String, String> params, Map<String, String> headers) {
        URI uri = buildUri(url, null);
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        if (params != null && params.isEmpty() == false) {
            for (Entry<String, String> item : params.entrySet()) {
                form.add(item.getKey(), item.getValue());
            }
        }
        return execute("POST", uri.toString(), () -> {
            RestClient.RequestBodySpec spec = restClient.post().uri(uri);
            applyHeaders(spec, headers, null);
            spec.contentType(MEDIA_FORM).body(form);
            return spec;
        });
    }

    public String postJson(String url, String json) {
        return postJson(url, json, null);
    }

    public String postJson(String url, String json, Map<String, String> headers) {
        Objects.requireNonNull(json, "json");
        URI uri = buildUri(url, null);
        return execute("POST", uri.toString(), () -> {
            RestClient.RequestBodySpec spec = restClient.post().uri(uri);
            applyHeaders(spec, headers, MediaType.APPLICATION_JSON_VALUE);
            spec.contentType(MEDIA_JSON).body(json);
            return spec;
        });
    }

    public String postXml(String url, String xml) {
        return postXml(url, xml, null);
    }

    public String postXml(String url, String xml, Map<String, String> headers) {
        Objects.requireNonNull(xml, "xml");
        URI uri = buildUri(url, null);
        return execute("POST", uri.toString(), () -> {
            RestClient.RequestBodySpec spec = restClient.post().uri(uri);
            applyHeaders(spec, headers, null);
            spec.contentType(MEDIA_XML).body(xml);
            return spec;
        });
    }

    public String postPlain(String url, String text) {
        return postPlain(url, text, null);
    }

    public String postPlain(String url, String text, Map<String, String> headers) {
        Objects.requireNonNull(text, "text");
        URI uri = buildUri(url, null);
        return execute("POST", uri.toString(), () -> {
            RestClient.RequestBodySpec spec = restClient.post().uri(uri);
            applyHeaders(spec, headers, null);
            spec.contentType(MEDIA_PLAIN).body(text);
            return spec;
        });
    }

    public String putJson(String url, String json) {
        return putJson(url, json, null);
    }

    public String putJson(String url, String json, Map<String, String> headers) {
        Objects.requireNonNull(json, "json");
        URI uri = buildUri(url, null);
        return execute("PUT", uri.toString(), () -> {
            RestClient.RequestBodySpec spec = restClient.put().uri(uri);
            applyHeaders(spec, headers, MediaType.APPLICATION_JSON_VALUE);
            spec.contentType(MEDIA_JSON).body(json);
            return spec;
        });
    }

    public String uploadMedia(String url, Map<String, String> params, File file) {
        return upload(url, params, file, "media");
    }

    public String uploadPic(String url, Map<String, String> params, File file) {
        return upload(url, params, file, "pic");
    }

    public String uploadFile(String url, Map<String, String> params, File file) {
        return upload(url, params, file, "file");
    }

    public String upload(String url, Map<String, String> params, File file, String fileKey) {
        Objects.requireNonNull(fileKey, "fileKey");
        URI uri = buildUri(url, null);
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        if (file != null) {
            parts.add(fileKey, new FileSystemResource(file));
            parts.add("filename", file.getName());
            parts.add("filelength", String.valueOf(file.length()));
        }
        if (params != null && params.isEmpty() == false) {
            for (Entry<String, String> item : params.entrySet()) {
                parts.add(item.getKey(), item.getValue());
            }
        }
        // 预先序列化 multipart body 为字节数组，使请求能够携带 Content-Length。
        // 若直接以 StreamingHttpOutputMessage 交给 RestClient，JDK HttpClient 会使用
        // Transfer-Encoding: chunked，部分服务端（如微信素材上传接口）会直接返回 412。
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        HttpHeaders partHeaders = new HttpHeaders();
        HttpOutputMessage outputMessage = new HttpOutputMessage() {
            @Override
            public HttpHeaders getHeaders() {
                return partHeaders;
            }

            @Override
            public OutputStream getBody() {
                return body;
            }
        };
        try {
            multipartConverter.write(parts, ResolvableType.forInstance(parts), MediaType.MULTIPART_FORM_DATA,
                    outputMessage, null);
        } catch (IOException e) {
            throw new HttpBeautifyException(e);
        }
        byte[] bodyBytes = body.toByteArray();
        return execute("POST", uri.toString(), () -> {
            RestClient.RequestBodySpec spec = restClient.post().uri(uri);
            applyHeaders(spec, null, null);
            spec.contentType(partHeaders.getContentType()).body(bodyBytes);
            return spec;
        });
    }

    public void download(String url, String filePath) {
        download(url, filePath, null);
    }

    public void download(String url, String filePath, Map<String, String> headers) {
        Objects.requireNonNull(filePath, "filePath");
        URI uri = buildUri(url, null);
        int maxRetries = Math.max(0, config.getGoAwayRetry());
        for (int retry = 0;; retry++) {
            try {
                downloadOnce(uri, filePath, headers);
                return;
            } catch (HttpBeautifyException e) {
                // 状态码等显式异常，不重试
                throw e;
            } catch (Exception e) {
                if (retry < maxRetries && isGoAwayError(e)) {
                    LOG.warn("GOAWAY received, retry {}/{}, method:GET, url:{}", retry + 1, maxRetries, uri);
                    continue;
                }
                LOG.error("download error, url:{}", uri, e);
                throw new HttpBeautifyException(e);
            }
        }
    }

    private void downloadOnce(URI uri, String filePath, Map<String, String> headers) {
        RestClient.RequestHeadersSpec<?> spec = restClient.get().uri(uri);
        applyHeaders(spec, headers, null);
        spec.exchange((request, response) -> {
            int statusCode = response.getStatusCode().value();
            if (statusCode < 200 || statusCode >= 300) {
                LOG.error("download statusCode:{}, url:{}", statusCode, uri);
                throw new HttpBeautifyException(String.valueOf(statusCode));
            }
            File file = new File(filePath);
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            try (InputStream in = response.getBody(); FileOutputStream out = new FileOutputStream(file)) {
                in.transferTo(out);
            }
            return null;
        });
    }

    public static final class Builder {

        private final HttpBeautifyConfig.Builder configBuilder = HttpBeautifyConfig.builder();

        private Builder() {
        }

        public Builder config(HttpBeautifyConfig config) {
            Objects.requireNonNull(config, "config");
            this.configBuilder.userAgent(config.getUserAgent()).connectTimeout(config.getConnectTimeout())
                    .readTimeout(config.getReadTimeout()).goAwayRetry(config.getGoAwayRetry());
            if (config.getRequestFactory() != null) {
                this.configBuilder.requestFactory(config.getRequestFactory());
            }
            if (config.getRestClientCustomizer() != null) {
                this.configBuilder.restClientCustomizer(config.getRestClientCustomizer());
            }
            return this;
        }

        public Builder userAgent(String userAgent) {
            this.configBuilder.userAgent(userAgent);
            return this;
        }

        public Builder connectTimeout(Duration connectTimeout) {
            this.configBuilder.connectTimeout(connectTimeout);
            return this;
        }

        public Builder readTimeout(Duration readTimeout) {
            this.configBuilder.readTimeout(readTimeout);
            return this;
        }

        /**
         * 设置 HTTP/2 GOAWAY 重试次数，只允许 0（关闭）或 1（默认）。
         */
        public Builder goAwayRetry(int goAwayRetry) {
            this.configBuilder.goAwayRetry(goAwayRetry);
            return this;
        }

        public Builder requestFactory(ClientHttpRequestFactory requestFactory) {
            this.configBuilder.requestFactory(requestFactory);
            return this;
        }

        public Builder restClientCustomizer(Consumer<RestClient.Builder> restClientCustomizer) {
            this.configBuilder.restClientCustomizer(restClientCustomizer);
            return this;
        }

        public HttpBeautifyClient build() {
            return new HttpBeautifyClient(configBuilder.build());
        }
    }
}
