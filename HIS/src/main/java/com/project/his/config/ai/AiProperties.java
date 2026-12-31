package com.project.his.config.ai;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 相关配置
 */
@Data
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    private Rag rag = new Rag();

    private PgVector pgvector = new PgVector();

    private Memory memory = new Memory();

    private Quota quota = new Quota();

    @Data
    public static class Rag {
        /**
         * 是否启用 RAG
         */
        private boolean enabled = true;

        /**
         * 检索条数
         */
        private int topK = 4;

        /**
         * 相似度阈值
         */
        private double similarityThreshold = 0.5;

        /**
         * 过滤表达式（可选）
         */
        private String filterExpression;

        /**
         * 文本分块参数
         */
        private Chunk chunk = new Chunk();
    }

    @Data
    public static class Chunk {
        /**
         * 单个分块最大字符数
         */
        private int maxSize = 500;

        /**
         * 相邻分块重叠字符数
         */
        private int overlap = 100;

        /**
         * 分块最小字符数（过短会与相邻块合并）
         */
        private int minSize = 120;

        /**
         * 分块去重相似度阈值
         */
        private double dedupThreshold = 0.95;
    }

    @Data
    public static class Quota {
        /**
         * 是否启用 AI 每日问诊配额
         */
        private boolean enabled = true;

        /**
         * 单患者每日最大问诊次数
         */
        private int dailyQuestions = 50;
    }

    @Data
    public static class PgVector {
        /**
         * 向量维度
         */
        private int dimensions = 2048;

        /**
         * 是否自动初始化 schema
         */
        private boolean initializeSchema = false;

        private Datasource datasource = new Datasource();

        @Data
        public static class Datasource {
            /**
             * JDBC URL
             */
            private String url;

            /**
             * 用户名
             */
            private String username;

            /**
             * 密码
             */
            private String password;
        }
    }

    @Data
    public static class Memory {
        /**
         * Redis key 前缀
         */
        private String keyPrefix = "ai-chat-memory-";

        /**
         * TTL（秒）
         */
        private long ttlSeconds = 21600;

        /**
         * 最大消息数
         */
        private int maxMessages = 20;

        /**
         * 是否启用长对话摘要压缩
         */
        private boolean summaryEnabled = true;

        /**
         * 触发摘要压缩的消息数阈值
         */
        private int summaryTriggerMessages = 16;

        /**
         * 摘要后保留的最近消息数
         */
        private int summaryKeepRecent = 6;
    }
}
