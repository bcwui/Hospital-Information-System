package com.project.his.utils;

/**
 * 日志脱敏工具：避免 token、手机号、身份证号等敏感信息明文落日志
 */
public final class LogMaskUtils {

    private LogMaskUtils() {
    }

    /**
     * 通用脱敏：保留头部 keepHead 位、尾部 keepTail 位，中间以 * 替代；
     * 长度不足时整体打码，避免泄露。
     */
    public static String mask(String value, int keepHead, int keepTail) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int length = value.length();
        if (keepHead < 0) {
            keepHead = 0;
        }
        if (keepTail < 0) {
            keepTail = 0;
        }
        if (length <= keepHead + keepTail) {
            return "*".repeat(length);
        }
        return value.substring(0, keepHead)
                + "*".repeat(length - keepHead - keepTail)
                + value.substring(length - keepTail);
    }

    /**
     * 手机号脱敏：138****5678
     */
    public static String maskPhone(String phone) {
        return mask(phone, 3, 4);
    }

    /**
     * 身份证号脱敏：保留前 4 后 4
     */
    public static String maskIdCard(String idCard) {
        return mask(idCard, 4, 4);
    }

    /**
     * 邮箱脱敏：ab***@example.com
     */
    public static String maskEmail(String email) {
        if (email == null || email.isEmpty()) {
            return email;
        }
        int atIndex = email.indexOf('@');
        if (atIndex <= 0) {
            return mask(email, 1, 1);
        }
        String name = email.substring(0, atIndex);
        String domain = email.substring(atIndex);
        if (name.length() <= 2) {
            return "*".repeat(name.length()) + domain;
        }
        return name.substring(0, 2) + "*".repeat(name.length() - 2) + domain;
    }

    /**
     * 令牌脱敏：不输出任何明文内容，仅记录长度便于排查
     */
    public static String maskToken(String token) {
        if (token == null || token.isEmpty()) {
            return token;
        }
        return "****(len=" + token.length() + ")";
    }
}
