package com.bytehonor.sdk.beautify.http.util;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.regex.Pattern;

public final class HttpBeautifyUtils {

    private static final Pattern ENCODED_SEQUENCE = Pattern.compile("%[0-9A-Fa-f]{2}");

    private static final String ILLEGAL_URI_CHARS = "\"<>\\^`{|}";

    private HttpBeautifyUtils() {
    }

    /**
     * 保留合法 %XX 转义，仅对未编码的非法字符（空格、中文、控制字符等）进行 UTF-8 编码。
     */
    public static String encodeIllegalChars(String url) {
        Objects.requireNonNull(url, "url");
        byte[] bytes = url.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length + 16);
        for (int i = 0; i < bytes.length; i++) {
            int b = bytes[i] & 0xFF;
            if (b == '%' && i + 2 < bytes.length && isHex(bytes[i + 1]) && isHex(bytes[i + 2])) {
                sb.append('%').append((char) bytes[i + 1]).append((char) bytes[i + 2]);
                i += 2;
            } else if (b == '%' || b <= 0x20 || b >= 0x7F || ILLEGAL_URI_CHARS.indexOf(b) >= 0) {
                sb.append('%');
                sb.append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xF, 16)));
                sb.append(Character.toUpperCase(Character.forDigit(b & 0xF, 16)));
            } else {
                sb.append((char) b);
            }
        }
        return sb.toString();
    }

    private static boolean isHex(byte b) {
        return (b >= '0' && b <= '9') || (b >= 'a' && b <= 'f') || (b >= 'A' && b <= 'F');
    }

    public static boolean isPreEncoded(String url) {
        Objects.requireNonNull(url, "url");
        return ENCODED_SEQUENCE.matcher(url).find();
    }
}
