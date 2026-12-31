package com.project.his.utils;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.*;

class ClientIpUtilsTest {

    @Test
    void fallsBackToRemoteAddr() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");

        assertEquals("10.0.0.1", ClientIpUtils.getClientIp(request));
    }

    @Test
    void prefersFirstIpInXForwardedFor() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Forwarded-For", "203.0.113.5, 10.0.0.2");

        assertEquals("203.0.113.5", ClientIpUtils.getClientIp(request));
    }

    @Test
    void usesXRealIpWhenForwardedMissing() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Real-IP", "198.51.100.7");

        assertEquals("198.51.100.7", ClientIpUtils.getClientIp(request));
    }

    @Test
    void handlesNullRequest() {
        assertNull(ClientIpUtils.getClientIp(null));
    }
}
