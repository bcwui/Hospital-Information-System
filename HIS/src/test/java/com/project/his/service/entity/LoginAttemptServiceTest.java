package com.project.his.service.entity;

import com.project.his.config.AppSecurityProperties;
import com.project.his.exception.BusinessException;
import com.project.his.utils.redis.IRedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LoginAttemptServiceTest {

    private static final String ACCOUNT = "alice";
    private static final String FAIL_KEY = "his:auth:login:fail:" + ACCOUNT;
    private static final String LOCK_KEY = "his:auth:login:lock:" + ACCOUNT;
    private static final long WINDOW_MS = 10 * 60_000L;

    @Mock
    private IRedisService redisService;

    private AppSecurityProperties properties;
    private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        properties = new AppSecurityProperties();
        service = new LoginAttemptService(redisService, properties);
    }

    @Test
    void assertNotLocked_whenLockExists_throws() {
        when(redisService.isExists(LOCK_KEY)).thenReturn(true);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.assertNotLocked(ACCOUNT));
        assertTrue(ex.getMessage().contains("锁定"));
    }

    @Test
    void assertNotLocked_whenNotLocked_passes() {
        when(redisService.isExists(LOCK_KEY)).thenReturn(false);
        assertDoesNotThrow(() -> service.assertNotLocked(ACCOUNT));
    }

    @Test
    void recordFailure_belowThreshold_doesNotLock() {
        when(redisService.incrWithExpire(eq(FAIL_KEY), eq(WINDOW_MS))).thenReturn(4L);

        service.recordFailure(ACCOUNT);

        verify(redisService, never()).setValue(anyString(), anyString(), anyLong());
    }

    @Test
    void recordFailure_reachesThreshold_locksAccountAndClearsCounter() {
        when(redisService.incrWithExpire(eq(FAIL_KEY), eq(WINDOW_MS))).thenReturn(5L);

        service.recordFailure(ACCOUNT);

        verify(redisService).setValue(LOCK_KEY, "1", WINDOW_MS);
        verify(redisService).remove(FAIL_KEY);
    }

    @Test
    void recordSuccess_clearsFailureCounter() {
        service.recordSuccess(ACCOUNT);
        verify(redisService).remove(FAIL_KEY);
    }

    @Test
    void redisFailure_degradesGracefully() {
        when(redisService.isExists(anyString())).thenThrow(new RuntimeException("redis down"));
        assertDoesNotThrow(() -> service.assertNotLocked(ACCOUNT));

        when(redisService.incrWithExpire(anyString(), anyLong())).thenThrow(new RuntimeException("redis down"));
        assertDoesNotThrow(() -> service.recordFailure(ACCOUNT));
    }

    @Test
    void disabled_skipsRedis() {
        properties.getRateLimit().setEnabled(false);

        service.assertNotLocked(ACCOUNT);
        service.recordFailure(ACCOUNT);
        service.recordSuccess(ACCOUNT);

        verifyNoInteractions(redisService);
    }
}
