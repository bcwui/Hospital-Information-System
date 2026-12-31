package com.project.his.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口限流注解（固定时间窗口计数，基于 Redis）
 * <p>
 * 可标注在 Controller 方法或类上，由 {@code RateLimitInterceptor} 统一拦截处理。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    /**
     * 限流业务标识，为空时默认使用「类名.方法名」
     */
    String key() default "";

    /**
     * 窗口内允许的最大请求次数
     */
    int limit() default 20;

    /**
     * 时间窗口（秒）
     */
    int windowSeconds() default 60;

    /**
     * 限流维度：按登录用户或按客户端 IP
     */
    Dimension dimension() default Dimension.USER;

    /**
     * 触发限流时的提示信息
     */
    String message() default "操作过于频繁，请稍后再试";

    enum Dimension {
        USER, IP
    }
}
