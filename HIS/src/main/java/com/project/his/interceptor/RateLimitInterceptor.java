package com.project.his.interceptor;

import cn.dev33.satoken.stp.StpUtil;
import com.project.his.annotation.RateLimit;
import com.project.his.common.Constants;
import com.project.his.service.entity.RateLimitService;
import com.project.his.utils.ClientIpUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 接口限流拦截器：读取 Controller 上的 @RateLimit 注解并执行 Redis 固定窗口计数
 */
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimitService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RateLimit rateLimit = handlerMethod.getMethodAnnotation(RateLimit.class);
        if (rateLimit == null) {
            rateLimit = handlerMethod.getBeanType().getAnnotation(RateLimit.class);
        }
        if (rateLimit == null) {
            return true;
        }

        String dimensionValue;
        if (rateLimit.dimension() == RateLimit.Dimension.USER) {
            Object loginId = StpUtil.getLoginIdDefaultNull();
            dimensionValue = loginId != null ? String.valueOf(loginId) : ClientIpUtils.getClientIp(request);
        } else {
            dimensionValue = ClientIpUtils.getClientIp(request);
        }
        if (dimensionValue == null || dimensionValue.isEmpty()) {
            dimensionValue = "anonymous";
        }

        String baseKey = rateLimit.key().isEmpty()
                ? handlerMethod.getBeanType().getSimpleName() + "." + handlerMethod.getMethod().getName()
                : rateLimit.key();
        long windowBucket = System.currentTimeMillis() / 1000 / Math.max(rateLimit.windowSeconds(), 1);
        String redisKey = Constants.RedisKey.RATE_LIMIT + baseKey + ":" + dimensionValue + ":" + windowBucket;

        rateLimitService.check(redisKey, rateLimit.limit(), rateLimit.windowSeconds(), rateLimit.message());
        return true;
    }
}
