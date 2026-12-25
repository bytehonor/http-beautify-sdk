package com.bytehonor.sdk.beautify.http.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;

import com.bytehonor.sdk.beautify.http.config.HttpBeautifyConfig;
import com.bytehonor.sdk.beautify.http.exception.HttpBeautifyException;

/**
 * 验证 GOAWAY 重试白名单：只有 JDK HttpClient 的 HTTP/2 GOAWAY 协议错误、且仅幂等 GET（含
 * download）会重试；业务状态码、其他 IO 错误、POST 等绝不重试。
 */
class HttpBeautifyGoAwayRetryTest {

    private static final String URL = "http://example.test/settingFirmOffer/showAllLeaderList";

    private static final String GOAWAY_MESSAGE = "/172.16.212.233:36442: GOAWAY received";

    @Test
    void testGetRetriesOnceOnGoAway() {
        StubRequestFactory factory = new StubRequestFactory(1, GOAWAY_MESSAGE, 200, "ok");
        HttpBeautifyClient client = HttpBeautifyClient.builder().requestFactory(factory).build();
        assertEquals("ok", client.get(URL));
        assertEquals(2, factory.calls());
    }

    @Test
    void testGetRetriesOnlyOnceWhenGoAwayPersists() {
        StubRequestFactory factory = new StubRequestFactory(5, GOAWAY_MESSAGE, 200, "ok");
        HttpBeautifyClient client = HttpBeautifyClient.builder().requestFactory(factory).build();
        assertThrows(HttpBeautifyException.class, () -> client.get(URL));
        assertEquals(2, factory.calls());
    }

    @Test
    void testPostIsNotRetriedOnGoAway() {
        StubRequestFactory factory = new StubRequestFactory(5, GOAWAY_MESSAGE, 200, "ok");
        HttpBeautifyClient client = HttpBeautifyClient.builder().requestFactory(factory).build();
        assertThrows(HttpBeautifyException.class, () -> client.postJson(URL, "{}"));
        assertEquals(1, factory.calls());
    }

    @Test
    void testOtherIoExceptionIsNotRetried() {
        StubRequestFactory factory = new StubRequestFactory(5, "Connection reset", 200, "ok");
        HttpBeautifyClient client = HttpBeautifyClient.builder().requestFactory(factory).build();
        assertThrows(HttpBeautifyException.class, () -> client.get(URL));
        assertEquals(1, factory.calls());
    }

    @Test
    void testBusinessTextContainingGoAwayIsNotRetried() {
        StubRequestFactory factory = new StubRequestFactory(5, "upstream business error GOAWAY received", 200, "ok");
        HttpBeautifyClient client = HttpBeautifyClient.builder().requestFactory(factory).build();
        assertThrows(HttpBeautifyException.class, () -> client.get(URL));
        assertEquals(1, factory.calls());
    }

    @Test
    void testNon2xxStatusIsNotRetried() {
        StubRequestFactory factory = new StubRequestFactory(0, "", 403, "forbidden");
        HttpBeautifyClient client = HttpBeautifyClient.builder().requestFactory(factory).build();
        HttpBeautifyException ex = assertThrows(HttpBeautifyException.class, () -> client.get(URL));
        assertEquals("403", ex.getMessage());
        assertEquals(1, factory.calls());
    }

    @Test
    void testGoAwayRetryDisabled() {
        StubRequestFactory factory = new StubRequestFactory(1, GOAWAY_MESSAGE, 200, "ok");
        HttpBeautifyClient client = HttpBeautifyClient.builder().requestFactory(factory).goAwayRetry(0).build();
        assertThrows(HttpBeautifyException.class, () -> client.get(URL));
        assertEquals(1, factory.calls());
    }

    @Test
    void testDownloadRetriesOnceOnGoAway(@TempDir Path tempDir) throws IOException {
        StubRequestFactory factory = new StubRequestFactory(1, GOAWAY_MESSAGE, 200, "download-ok");
        HttpBeautifyClient client = HttpBeautifyClient.builder().requestFactory(factory).build();
        Path target = tempDir.resolve("out.txt");
        client.download(URL, target.toString());
        assertEquals("download-ok", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(2, factory.calls());
    }

    @Test
    void testGoAwayRetryRange() {
        assertThrows(IllegalArgumentException.class, () -> HttpBeautifyConfig.builder().goAwayRetry(2));
        assertThrows(IllegalArgumentException.class, () -> HttpBeautifyConfig.builder().goAwayRetry(-1));
    }

    private static final class StubRequestFactory implements ClientHttpRequestFactory {

        private final int failures;

        private final String failureMessage;

        private final int statusCode;

        private final String responseBody;

        private final AtomicInteger calls = new AtomicInteger();

        StubRequestFactory(int failures, String failureMessage, int statusCode, String responseBody) {
            this.failures = failures;
            this.failureMessage = failureMessage;
            this.statusCode = statusCode;
            this.responseBody = responseBody;
        }

        @Override
        public ClientHttpRequest createRequest(URI uri, HttpMethod httpMethod) throws IOException {
            if (calls.incrementAndGet() <= failures) {
                throw new IOException(failureMessage);
            }
            return new StubRequest(uri, httpMethod, statusCode, responseBody);
        }

        int calls() {
            return calls.get();
        }
    }

    private static final class StubRequest implements ClientHttpRequest {

        private final URI uri;

        private final HttpMethod method;

        private final int statusCode;

        private final String responseBody;

        private final HttpHeaders headers = new HttpHeaders();

        private final ByteArrayOutputStream body = new ByteArrayOutputStream();

        private final Map<String, Object> attributes = new HashMap<>();

        StubRequest(URI uri, HttpMethod method, int statusCode, String responseBody) {
            this.uri = uri;
            this.method = method;
            this.statusCode = statusCode;
            this.responseBody = responseBody;
        }

        @Override
        public HttpMethod getMethod() {
            return method;
        }

        @Override
        public URI getURI() {
            return uri;
        }

        @Override
        public Map<String, Object> getAttributes() {
            return attributes;
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }

        @Override
        public OutputStream getBody() {
            return body;
        }

        @Override
        public ClientHttpResponse execute() {
            return new StubResponse(statusCode, responseBody);
        }
    }

    private static final class StubResponse implements ClientHttpResponse {

        private final int statusCode;

        private final String responseBody;

        StubResponse(int statusCode, String responseBody) {
            this.statusCode = statusCode;
            this.responseBody = responseBody;
        }

        @Override
        public HttpStatusCode getStatusCode() {
            return HttpStatusCode.valueOf(statusCode);
        }

        @Override
        public String getStatusText() {
            return "";
        }

        @Override
        public HttpHeaders getHeaders() {
            return new HttpHeaders();
        }

        @Override
        public InputStream getBody() {
            return new ByteArrayInputStream(responseBody.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() {
        }
    }
}
