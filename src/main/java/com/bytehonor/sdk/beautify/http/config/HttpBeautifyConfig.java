package com.bytehonor.sdk.beautify.http.config;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;

import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Immutable configuration for {@code HttpBeautifyClient}.
 *
 * <p>By default the SDK uses the JDK built-in {@link java.net.http.HttpClient} through Spring's
 * {@code JdkClientHttpRequestFactory}. Callers that need advanced connection pooling, proxy or TLS
 * control can supply an Apache HttpClient 5 based {@code HttpComponentsClientHttpRequestFactory}
 * themselves via {@link Builder#requestFactory(ClientHttpRequestFactory)}.</p>
 * 
 * @author lijianqiang
 */
public final class HttpBeautifyConfig {

    public static final String DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36";

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);

    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(5);

    /**
     * HTTP/2 GOAWAY 重试次数默认值（1 次）。
     */
    public static final int DEFAULT_GOAWAY_RETRY = 1;

    private final String userAgent;

    private final Duration connectTimeout;

    private final Duration readTimeout;

    private final int goAwayRetry;

    private final ClientHttpRequestFactory requestFactory;

    private final Consumer<RestClient.Builder> restClientCustomizer;

    private HttpBeautifyConfig(Builder builder) {
        this.userAgent = builder.userAgent;
        this.connectTimeout = builder.connectTimeout;
        this.readTimeout = builder.readTimeout;
        this.goAwayRetry = builder.goAwayRetry;
        this.requestFactory = builder.requestFactory;
        this.restClientCustomizer = builder.restClientCustomizer;
    }

    private static class Holder {
        private static final HttpBeautifyConfig DEFAULTS = builder().build();
    }

    /**
     * Shared default configuration instance.
     */
    public static HttpBeautifyConfig config() {
        return Holder.DEFAULTS;
    }

    public static HttpBeautifyConfig defaults() {
        return config();
    }

    public static Builder builder() {
        return new Builder();
    }

    public String getUserAgent() {
        return userAgent;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    /**
     * HTTP/2 GOAWAY 重试次数（0 关闭，默认 1）。
     * <p>
     * 仅当 JDK HttpClient 在 HTTP/2 连接上收到服务端 GOAWAY 帧（{@code IOException} 消息以
     * {@code ": GOAWAY received"} 结尾）时触发，且仅对幂等 GET 请求（含 download）生效；
     * 非 2xx 状态码、超时、连接重置等其他异常一律不重试。
     * </p>
     */
    public int getGoAwayRetry() {
        return goAwayRetry;
    }

    /**
     * Custom request factory, or {@code null} when the default JDK HttpClient based factory is used.
     */
    public ClientHttpRequestFactory getRequestFactory() {
        return requestFactory;
    }

    /**
     * Optional customizer applied to the underlying {@link RestClient.Builder} before it is built.
     */
    public Consumer<RestClient.Builder> getRestClientCustomizer() {
        return restClientCustomizer;
    }

    public static final class Builder {

        private String userAgent = DEFAULT_USER_AGENT;

        private Duration connectTimeout = DEFAULT_CONNECT_TIMEOUT;

        private Duration readTimeout = DEFAULT_READ_TIMEOUT;

        private int goAwayRetry = DEFAULT_GOAWAY_RETRY;

        private ClientHttpRequestFactory requestFactory;

        private Consumer<RestClient.Builder> restClientCustomizer;

        private Builder() {
        }

        public Builder userAgent(String userAgent) {
            this.userAgent = Objects.requireNonNull(userAgent, "userAgent");
            return this;
        }

        public Builder connectTimeout(Duration connectTimeout) {
            this.connectTimeout = requireNonNegative(connectTimeout, "connectTimeout");
            return this;
        }

        public Builder readTimeout(Duration readTimeout) {
            this.readTimeout = requireNonNegative(readTimeout, "readTimeout");
            return this;
        }

        /**
         * 设置 HTTP/2 GOAWAY 重试次数，只允许 0（关闭）或 1（默认）。
         * <p>
         * 该重试仅适用于 JDK HttpClient 收到的 HTTP/2 GOAWAY 帧，且只对幂等 GET 请求生效；
         * 不用于业务状态码、超时或连接重置等异常。
         * </p>
         */
        public Builder goAwayRetry(int goAwayRetry) {
            if (goAwayRetry < 0 || goAwayRetry > 1) {
                throw new IllegalArgumentException("goAwayRetry must be 0 or 1");
            }
            this.goAwayRetry = goAwayRetry;
            return this;
        }

        /**
         * Use a caller supplied request factory, for example Spring's
         * {@code HttpComponentsClientHttpRequestFactory} backed by Apache HttpClient 5.
         * When set, the JDK client and the connect/read timeout settings are not used for that factory.
         */
        public Builder requestFactory(ClientHttpRequestFactory requestFactory) {
            this.requestFactory = Objects.requireNonNull(requestFactory, "requestFactory");
            return this;
        }

        /**
         * Customize the {@link RestClient.Builder}, e.g. to add interceptors or message converters.
         */
        public Builder restClientCustomizer(Consumer<RestClient.Builder> restClientCustomizer) {
            this.restClientCustomizer = Objects.requireNonNull(restClientCustomizer, "restClientCustomizer");
            return this;
        }

        public HttpBeautifyConfig build() {
            return new HttpBeautifyConfig(this);
        }

        private static Duration requireNonNegative(Duration duration, String name) {
            Objects.requireNonNull(duration, name);
            if (duration.isNegative()) {
                throw new IllegalArgumentException(name + " must not be negative");
            }
            return duration;
        }
    }
}
