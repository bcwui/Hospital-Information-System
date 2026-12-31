package com.project.his.service.entity;

import com.project.his.config.AppSecurityProperties;
import com.project.his.exception.RateLimitException;
import com.project.his.utils.redis.IRedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RateLimitServiceTest {

    private static final String KEY = "his:ratelimit:test:1:100";

    @Mock
    private IRedisService redisService;

    private AppSecurityProperties properties;
    private RateLimitService service;

    @BeforeEach
    void setUp() {
        properties = new AppSecurityProperties();
        service = new RateLimitService(redisService, properties);
    }

    @Test
    void check_withinLimit_passes() {
        when(redisService.incrWithExpire(KEY, 60_000L)).thenReturn(1L);
        assertDoesNotThrow(() -> service.check(KEY, 2, 60, "too many"));
    }

    @Test
    void check_exceedsLimit_throwsRateLimitException() {
        when(redisService.incrWithExpire(KEY, 60_000L)).thenReturn(3L);

        RateLimitException ex = assertThrows(RateLimitException.class,
                () -> service.check(KEY, 2, 60, "请求过于频繁"));
        assertEquals("请求过于频繁", ex.getMessage());
    }

    @Test
    void check_redisFailure_passesThrough() {
        when(redisService.incrWithExpire(anyString(), anyLong())).thenThrow(new RuntimeException("redis down"));
        assertDoesNotThrow(() -> service.check(KEY, 2, 60, "too many"));
    }

    @Test
    void check_disabled_skipsRedis() {
        properties.getRateLimit().setEnabled(false);

        service.check(KEY, 1, 60, "too many");

        verifyNoInteractions(redisService);
    }
}
