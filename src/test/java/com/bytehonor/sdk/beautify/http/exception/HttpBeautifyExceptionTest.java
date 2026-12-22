package com.bytehonor.sdk.beautify.http.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;

import org.junit.jupiter.api.Test;

class HttpBeautifyExceptionTest {

    @Test
    void testConstructors() {
        assertNull(new HttpBeautifyException().getMessage());
        assertEquals("404", new HttpBeautifyException("404").getMessage());

        IOException cause = new IOException("boom");
        HttpBeautifyException wrapped = new HttpBeautifyException(cause);
        assertInstanceOf(IOException.class, wrapped.getCause());
        assertEquals(cause, wrapped.getCause());
    }
}
