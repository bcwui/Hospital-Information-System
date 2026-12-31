package com.project.his.filter;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @Test
    void generatesTraceIdWhenHeaderMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        String traceId = response.getHeader(TraceIdFilter.TRACE_ID_HEADER);
        assertNotNull(traceId);
        assertTrue(traceId.matches("[a-f0-9]{32}"), "生成的 traceId 应为 32 位十六进制");
        assertNull(MDC.get(TraceIdFilter.TRACE_ID_MDC_KEY), "请求结束后应清理 MDC");
    }

    @Test
    void reusesValidIncomingTraceId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, "trace-12345678");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals("trace-12345678", response.getHeader(TraceIdFilter.TRACE_ID_HEADER));
    }

    @Test
    void replacesIllegalTraceId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        String illegal = "<script>alert(1)</script>";
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, illegal);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        String traceId = response.getHeader(TraceIdFilter.TRACE_ID_HEADER);
        assertNotNull(traceId);
        assertNotEquals(illegal, traceId);
        assertTrue(traceId.matches("[a-f0-9]{32}"));
    }
}
