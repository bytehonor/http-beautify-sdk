package com.bytehonor.sdk.beautify.http.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;

import com.bytehonor.sdk.beautify.http.config.HttpBeautifyConfig;
import com.bytehonor.sdk.beautify.http.exception.HttpBeautifyException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

class HttpBeautifyClientTest {

    private static HttpServer server;

    private static String baseUrl;

    private static final AtomicReference<String> LAST_BODY = new AtomicReference<>("");

    private static final AtomicReference<String> LAST_QUERY = new AtomicReference<>("");

    private static final AtomicReference<String> LAST_UA = new AtomicReference<>("");

    private static final AtomicReference<String> LAST_CUSTOM = new AtomicReference<>("");

    private static final AtomicReference<String> LAST_CONTENT_TYPE = new AtomicReference<>("");

    private static final AtomicReference<List<String>> LAST_ACCEPT_ENCODINGS = new AtomicReference<>(List.of());

    private static final AtomicReference<String> LAST_CONTENT_LENGTH = new AtomicReference<>("");

    private static final AtomicReference<String> LAST_TRANSFER_ENCODING = new AtomicReference<>("");

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/echo", exchange -> {
            LAST_BODY.set(readBody(exchange));
            LAST_QUERY.set(exchange.getRequestURI().getRawQuery());
            LAST_UA.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            LAST_CUSTOM.set(exchange.getRequestHeaders().getFirst("X-Test"));
            LAST_CONTENT_TYPE.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            LAST_ACCEPT_ENCODINGS.set(exchange.getRequestHeaders().getOrDefault("Accept-Encoding", List.of()));
            LAST_CONTENT_LENGTH.set(exchange.getRequestHeaders().getFirst("Content-Length"));
            LAST_TRANSFER_ENCODING.set(exchange.getRequestHeaders().getFirst("Transfer-Encoding"));
            respond(exchange, 200, "ok:" + exchange.getRequestMethod());
        });
        server.createContext("/status", exchange -> respond(exchange, 404, "not-found"));
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(1500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, 200, "slow");
        });
        server.createContext("/file", exchange -> respond(exchange, 200, "download-content-123"));
        server.createContext("/forbidden", exchange -> respond(exchange, 403, "forbidden"));
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeEach
    void reset() {
        LAST_BODY.set("");
        LAST_QUERY.set("");
        LAST_UA.set("");
        LAST_CUSTOM.set("");
        LAST_CONTENT_TYPE.set("");
        LAST_ACCEPT_ENCODINGS.set(List.of());
        LAST_CONTENT_LENGTH.set("");
        LAST_TRANSFER_ENCODING.set("");
    }

    @Test
    void testGetWithParamsAndHeaders() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("a", "1");
        params.put("b", "two words");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Test", "yes");
        String result = HttpBeautify.get(baseUrl + "/echo?existing=0", params, headers);
        assertEquals("ok:GET", result);
        assertEquals("existing=0&a=1&b=two%20words", LAST_QUERY.get());
        assertEquals(HttpBeautifyConfig.DEFAULT_USER_AGENT, LAST_UA.get());
        assertEquals("yes", LAST_CUSTOM.get());
    }

    @Test
    void testGetWithPreEncodedUrlKeepsEscapes() {
        String encoded = "%7B%22screen_name%22%3A%22elonmusk%22%7D";
        String result = HttpBeautify.get(baseUrl + "/echo?variables=" + encoded + "&features=%7B%22a%22%3Atrue%7D");
        assertEquals("ok:GET", result);
        assertEquals("variables=" + encoded + "&features=%7B%22a%22%3Atrue%7D", LAST_QUERY.get());
    }

    @Test
    void testGetWithPreEncodedUrlAndParams() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("a", "1");
        params.put("b", "two words");
        String result = HttpBeautify.get(
                baseUrl + "/echo?variables=%7B%22screen_name%22%3A%22elonmusk%22%7D", params);
        assertEquals("ok:GET", result);
        assertEquals("variables=%7B%22screen_name%22%3A%22elonmusk%22%7D&a=1&b=two%20words", LAST_QUERY.get());
    }

    @Test
    void testGetWithPreEncodedUrlAndRawChars() {
        String result = HttpBeautify.get(baseUrl + "/echo?variables=%7B%22q%22%3A%22中文 空格%22%7D");
        assertEquals("ok:GET", result);
        assertEquals(
                "variables=%7B%22q%22%3A%22%E4%B8%AD%E6%96%87%20%E7%A9%BA%E6%A0%BC%22%7D",
                LAST_QUERY.get());
    }

    @Test
    void testGetWithRawUrlEncodesOnce() {
        String result = HttpBeautify.get(baseUrl + "/echo?q=中文 空格");
        assertEquals("ok:GET", result);
        assertEquals("q=%E4%B8%AD%E6%96%87%20%E7%A9%BA%E6%A0%BC", LAST_QUERY.get());
    }

    @Test
    void testCustomUserAgentHeaderOverridesDefault() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", "CustomUA/1.0");
        HttpBeautify.get(baseUrl + "/echo", null, headers);
        assertEquals("CustomUA/1.0", LAST_UA.get());
    }

    @Test
    void testPostForm() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("k1", "v1");
        params.put("k2", "v 2");
        String result = HttpBeautify.postForm(baseUrl + "/echo", params);
        assertEquals("ok:POST", result);
        assertTrue(LAST_CONTENT_TYPE.get().startsWith("application/x-www-form-urlencoded"));
        assertEquals("k1=v1&k2=v+2", LAST_BODY.get());
    }

    @Test
    void testPostJsonAndPutJson() {
        assertEquals("ok:POST", HttpBeautify.postJson(baseUrl + "/echo", "{\"a\":1}"));
        assertTrue(LAST_CONTENT_TYPE.get().startsWith("application/json"));
        assertEquals("{\"a\":1}", LAST_BODY.get());

        assertEquals("ok:PUT", HttpBeautify.putJson(baseUrl + "/echo", "{\"b\":2}", null));
        assertTrue(LAST_CONTENT_TYPE.get().startsWith("application/json"));
        assertEquals("{\"b\":2}", LAST_BODY.get());
    }

    @Test
    void testPostXmlAndPlain() {
        assertEquals("ok:POST", HttpBeautify.postXml(baseUrl + "/echo", "<a>1</a>"));
        assertTrue(LAST_CONTENT_TYPE.get().startsWith("application/xml"));
        assertEquals("<a>1</a>", LAST_BODY.get());

        assertEquals("ok:POST", HttpBeautify.postPlain(baseUrl + "/echo", "hello"));
        assertTrue(LAST_CONTENT_TYPE.get().startsWith("text/plain"));
        assertEquals("hello", LAST_BODY.get());
    }

    @Test
    void testUploadMultipart(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("demo.txt");
        Files.writeString(file, "file-content-123", StandardCharsets.UTF_8);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("k", "v");
        String result = HttpBeautify.uploadPic(baseUrl + "/echo", params, file.toFile());
        assertEquals("ok:POST", result);
        assertTrue(LAST_CONTENT_TYPE.get().startsWith("multipart/form-data"));
        assertTrue(LAST_CONTENT_LENGTH.get() != null && !LAST_CONTENT_LENGTH.get().isEmpty(),
                "multipart upload should send Content-Length");
        assertTrue(LAST_TRANSFER_ENCODING.get() == null, "multipart upload should not use chunked encoding");
        String body = LAST_BODY.get();
        assertTrue(body.contains("name=\"pic\""), body);
        assertTrue(body.contains("filename=\"demo.txt\""), body);
        assertTrue(body.contains("file-content-123"), body);
        assertTrue(body.contains("name=\"filename\""), body);
        assertTrue(body.contains("name=\"filelength\""), body);
        assertTrue(body.contains("name=\"k\""), body);
    }

    @Test
    void testDownload(@TempDir Path tempDir) throws IOException {
        Path target = tempDir.resolve("nested/out.txt");
        HttpBeautify.download(baseUrl + "/file", target.toString());
        assertEquals("download-content-123", Files.readString(target, StandardCharsets.UTF_8));

        assertThrows(HttpBeautifyException.class,
                () -> HttpBeautify.download(baseUrl + "/forbidden", target.toString()));
    }

    @Test
    void testNon2xxThrows() {
        HttpBeautifyException ex = assertThrows(HttpBeautifyException.class,
                () -> HttpBeautify.get(baseUrl + "/status"));
        assertNotNull(ex);
        assertThrows(HttpBeautifyException.class, () -> HttpBeautify.postJson(baseUrl + "/status", "{}"));
    }

    @Test
    void testReadTimeout() {
        HttpBeautifyClient client = HttpBeautifyClient.builder().readTimeout(Duration.ofMillis(300)).build();
        assertThrows(HttpBeautifyException.class, () -> client.get(baseUrl + "/slow"));
    }

    @Test
    void testSingleAcceptEncodingHeader() {
        HttpBeautify.get(baseUrl + "/echo");
        assertEquals(List.of("gzip, deflate"), LAST_ACCEPT_ENCODINGS.get());

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept-Encoding", "identity");
        HttpBeautify.get(baseUrl + "/echo", null, headers);
        assertEquals(List.of("identity"), LAST_ACCEPT_ENCODINGS.get());
    }

    @Test
    void testCustomRequestFactoryWithApacheHttpClient5() {
        HttpBeautifyConfig config = HttpBeautifyConfig.builder()
                .requestFactory(new HttpComponentsClientHttpRequestFactory(HttpClients.createDefault())).build();
        HttpBeautifyClient client = HttpBeautifyClient.create(config);
        assertEquals("ok:GET", client.get(baseUrl + "/echo"));
    }

    @Test
    void testCustomRestClientCustomizer() {
        HttpBeautifyClient client = HttpBeautifyClient.builder()
                .restClientCustomizer(builder -> builder.defaultHeader("X-Test", "from-customizer")).build();
        assertEquals("ok:GET", client.get(baseUrl + "/echo"));
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
