package com.project.his.service.entity;

import com.project.his.config.AppSecurityProperties;
import com.project.his.exception.RateLimitException;
import com.project.his.utils.redis.IRedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 固定时间窗口限流检查（基于 Redis 原子计数）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RateLimitService {

    private final IRedisService redisService;
    private final AppSecurityProperties securityProperties;

    /**
     * 检查并计数，超过阈值抛出 RateLimitException；Redis 异常时降级放行
     *
     * @param key           限流 key（包含维度值与时间窗口桶）
     * @param limit         窗口内最大请求次数
     * @param windowSeconds 窗口秒数
     * @param message       超限提示信息
     */
    public void check(String key, int limit, int windowSeconds, String message) {
        if (!securityProperties.getRateLimit().isEnabled()) {
            return;
        }
        try {
            long count = redisService.incrWithExpire(key, Math.max(windowSeconds, 1) * 1000L);
            if (count > limit) {
                throw new RateLimitException(message);
            }
        } catch (RateLimitException e) {
            throw e;
        } catch (Exception e) {
            log.warn("限流检查失败，降级放行: {}", e.getMessage());
        }
    }
}
