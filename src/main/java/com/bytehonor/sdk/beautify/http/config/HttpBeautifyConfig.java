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

    private final String userAgent;

    private final Duration connectTimeout;

    private final Duration readTimeout;

    private final ClientHttpRequestFactory requestFactory;

    private final Consumer<RestClient.Builder> restClientCustomizer;

    private HttpBeautifyConfig(Builder builder) {
        this.userAgent = builder.userAgent;
        this.connectTimeout = builder.connectTimeout;
        this.readTimeout = builder.readTimeout;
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
