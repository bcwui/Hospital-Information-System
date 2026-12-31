package com.project.his.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 业务配置属性注册（安全限流、预约提醒等）
 */
@Configuration
@EnableConfigurationProperties({AppSecurityProperties.class, AppointmentProperties.class})
public class AppPropertiesConfig {
}
