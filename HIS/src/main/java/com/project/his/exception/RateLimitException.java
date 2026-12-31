package com.project.his.exception;

/**
 * 限流/防爆破异常（HTTP 429 Too Many Requests）
 */
public class RateLimitException extends RuntimeException {

    public RateLimitException(String message) {
        super(message);
    }
}
