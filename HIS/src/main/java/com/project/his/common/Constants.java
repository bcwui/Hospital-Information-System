package com.project.his.common;

/**
 * 系统常量类
 */
public class Constants {

    /**
     * 密码加密盐
     */
    public static final String SALT = "HIS_SALT_2025#@!";

    /**
     * MinIO存储相关常量
     */
    public static class MinioConstants {
        /**
         * 用户头像存储桶名称
         */
        public static final String USER_AVATAR_BUCKET = "his-user-avatars";

        /**
         * 默认用户头像URL
         */
        public static final String DEFAULT_AVATAR_URL = "https://cube.elemecdn.com/0/88/03b0d39583f48206768a7534e55bcpng.png";
    }

    /**
     * Redis Key前缀
     */
    public static class RedisKey {
        /**
         * 邮箱验证码前缀
         */
        public static final String HIS_MAIL_CODE = "his:mail:code:";

        /**
         * 邮箱验证码发送冷却前缀
         */
        public static final String HIS_MAIL_COOLDOWN = "his:mail:cooldown:";

        /**
         * AI 问诊限流前缀
         */
        public static final String AI_CONSULT_RATE_LIMIT = "ai_consult:rate:";

        /**
         * 预约提醒延迟队列（就诊前提醒）
         */
        public static final String APPOINTMENT_DELAY_REMINDER = "his:appointment:delay:reminder";

        /**
         * 预约超时自动取消延迟队列
         */
        public static final String APPOINTMENT_DELAY_EXPIRE = "his:appointment:delay:expire";

        /**
         * 预约提醒已发送去重标记前缀（延迟任务与定时补偿共用）
         */
        public static final String APPOINTMENT_REMINDER_DEDUP = "his:appointment:reminder:sent:";

        /**
         * 预约延迟任务失效标记前缀（取消预约后写入）
         */
        public static final String APPOINTMENT_DELAY_CANCEL = "his:appointment:delay:cancel:";

        /**
         * 字典缓存前缀（科室/门诊/医生/药品）
         */
        public static final String CACHE_DEPARTMENTS = "his:cache:departments";
        public static final String CACHE_CLINICS = "his:cache:clinics:";
        public static final String CACHE_DOCTORS = "his:cache:doctors:";
        public static final String CACHE_DRUGS = "his:cache:drugs:";

        /**
         * 登录失败计数与锁定前缀
         */
        public static final String AUTH_LOGIN_FAIL = "his:auth:login:fail:";
        public static final String AUTH_LOGIN_LOCK = "his:auth:login:lock:";

        /**
         * 验证码 IP 维度限流前缀
         */
        public static final String HIS_MAIL_IP_RATE = "his:auth:email:ip:";

        /**
         * 通用接口限流前缀
         */
        public static final String RATE_LIMIT = "his:ratelimit:";

        /**
         * AI 每日问诊配额前缀
         */
        public static final String AI_QUOTA_DAILY = "his:ai:quota:daily:";

        /**
         * AI 工具调用审计前缀
         */
        public static final String AI_AUDIT = "his:ai:audit:";

        /**
         * AI问诊会话前缀
         */
        public static final String AI_CONSULT_SESSION = "ai_consult:session:";

        /**
         * AI问诊锁前缀
         */
        public static final String AI_CONSULT_LOCK = "ai_consult:lock:";

        /**
         * RAG内置语料导入标记
         */
        public static final String RAG_IMPORTED = "his:rag:imported";

        /**
         * RAG已上传PDF文件名集合
         */
        public static final String RAG_PDF_UPLOADED = "his:rag:pdf:uploaded";
    }

    /**
     * AI服务相关常量
     */
    public static class AIConstants {
        /**
         * 会话过期时间（1小时）
         */
        public static final long SESSION_EXPIRE_HOURS = 1;

        /**
         * 分布式锁等待时间（秒）
         */
        public static final long LOCK_WAIT_TIME = 5;

        /**
         * 分布式锁租约时间（秒）
         */
        public static final long LOCK_LEASE_TIME = 10;
    }
}
