package com.project.his.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 安全与限流相关配置（app.security）
 */
@Data
@ConfigurationProperties(prefix = "app.security")
public class AppSecurityProperties {

    private RateLimit rateLimit = new RateLimit();

    @Data
    public static class RateLimit {
        /**
         * 是否启用限流与防爆破
         */
        private boolean enabled = true;

        /**
         * 登录连续失败多少次后锁定账号
         */
        private int loginFailThreshold = 5;

        /**
         * 登录失败锁定时长（分钟）
         */
        private int loginLockMinutes = 10;

        /**
         * 同一 IP 每小时最多发送验证码次数
         */
        private int emailIpPerHour = 10;
    }
}
