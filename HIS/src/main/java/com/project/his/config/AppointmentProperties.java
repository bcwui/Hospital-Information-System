package com.project.his.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 预约提醒相关配置（app.appointment）
 */
@Data
@ConfigurationProperties(prefix = "app.appointment")
public class AppointmentProperties {

    private Reminder reminder = new Reminder();

    @Data
    public static class Reminder {
        /**
         * 是否启用延迟队列提醒（关闭后仅保留定时对账任务）
         */
        private boolean enabled = true;

        /**
         * 提前多少小时提醒（用于计算提醒投递时间）
         */
        private int advanceHours = 24;
    }
}
