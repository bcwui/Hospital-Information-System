package com.project.his;

import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Spring 上下文冒烟测试：使用 test profile 隔离外部依赖，
 * RedissonClient 以 Mock 注入，无需启动 Redis/MySQL/MinIO/PostgreSQL 即可运行。
 */
@SpringBootTest
@ActiveProfiles("test")
class HisApplicationTests {

    @MockitoBean
    private RedissonClient redissonClient;

    @Test
    void contextLoads() {
    }

}
