package com.project.his.service.entity;

import com.project.his.common.Constants;
import com.project.his.config.AppSecurityProperties;
import com.project.his.exception.BusinessException;
import com.project.his.utils.redis.IRedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 登录失败计数与账号锁定（防暴力破解）
 * <p>
 * 同一账号在窗口期内连续失败达到阈值后锁定一段时间；Redis 异常时降级放行，避免影响正常登录。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginAttemptService {

    private final IRedisService redisService;
    private final AppSecurityProperties securityProperties;

    public void assertNotLocked(String account) {
        if (!enabled()) {
            return;
        }
        try {
            if (Boolean.TRUE.equals(redisService.isExists(lockKey(account)))) {
                int lockMinutes = securityProperties.getRateLimit().getLoginLockMinutes();
                throw new BusinessException("登录失败次数过多，账号已锁定，请" + lockMinutes + "分钟后再试");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("登录锁定检查失败，降级放行: {}", e.getMessage());
        }
    }

    public void recordFailure(String account) {
        if (!enabled()) {
            return;
        }
        try {
            long fails = redisService.incrWithExpire(failKey(account), windowMillis());
            int threshold = securityProperties.getRateLimit().getLoginFailThreshold();
            if (fails >= threshold) {
                redisService.setValue(lockKey(account), "1", windowMillis());
                redisService.remove(failKey(account));
                log.warn("账号 {} 连续登录失败 {} 次，已锁定 {} 分钟",
                        account, fails, securityProperties.getRateLimit().getLoginLockMinutes());
            }
        } catch (Exception e) {
            log.warn("记录登录失败次数异常，忽略: {}", e.getMessage());
        }
    }

    public void recordSuccess(String account) {
        if (!enabled()) {
            return;
        }
        try {
            redisService.remove(failKey(account));
        } catch (Exception e) {
            log.warn("清理登录失败计数异常，忽略: {}", e.getMessage());
        }
    }

    private boolean enabled() {
        return securityProperties.getRateLimit().isEnabled();
    }

    private long windowMillis() {
        return securityProperties.getRateLimit().getLoginLockMinutes() * 60_000L;
    }

    private String failKey(String account) {
        return Constants.RedisKey.AUTH_LOGIN_FAIL + account;
    }

    private String lockKey(String account) {
        return Constants.RedisKey.AUTH_LOGIN_LOCK + account;
    }
}
