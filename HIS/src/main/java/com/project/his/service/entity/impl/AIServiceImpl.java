package com.project.his.service.entity.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.project.his.common.Constants;
import com.project.his.config.ai.AiProperties;
import com.project.his.exception.BusinessException;
import com.project.his.config.ai.event.AiEvent;
import com.project.his.config.ai.event.AiEventSinkRegistry;
import com.project.his.config.ai.event.ToolEventEmitter;
import com.project.his.config.ai.tools.PatientContext;
import com.project.his.config.ai.tools.PatientContextHolder;
import com.project.his.config.ai.tools.ToolResultEmitterHolder;
import com.project.his.domain.dto.*;
import com.project.his.domain.po.AiConsultRecord;
import com.project.his.mapper.AiConsultRecordMapper;
import com.project.his.service.entity.IAIService;
import com.project.his.utils.redis.IRedisService;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RMap;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * <p>
 * AI 问诊记录表 服务实现类
 * </p>
 *
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AIServiceImpl extends ServiceImpl<AiConsultRecordMapper, AiConsultRecord> implements IAIService {

    private final IRedisService redisService;

    @Lazy
    private final ChatClient chatClient;

    private final ChatMemoryRepository chatMemoryRepository;

    private final org.springframework.core.io.ResourceLoader resourceLoader;

    private final MeterRegistry meterRegistry;

    private final AiProperties aiProperties;

    private static final String META_CREATE_TIME = "createTime";

    private static final DateTimeFormatter META_TIME_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private static final ZoneId DEFAULT_ZONE = ZoneId.systemDefault();
    
    /**
     * 获取Redis中的会话Map（带分布式锁）
     */
    private RMap<String, Object> getSessionMap(String sessionId) {
        String redisKey = Constants.RedisKey.AI_CONSULT_SESSION + sessionId;
        RMap<String, Object> sessionMap = redisService.getMap(redisKey);
        
        // 重置过期时间
        sessionMap.expire(Duration.ofHours(Constants.AIConstants.SESSION_EXPIRE_HOURS));
        
        return sessionMap;
    }
    
    /**
     * 获取分布式锁
     */
    private RLock getSessionLock(String sessionId) {
        String lockKey = Constants.RedisKey.AI_CONSULT_LOCK + sessionId;
        return redisService.getLock(lockKey);
    }
    
    /**
     * 将会话保存到Redis（带分布式锁）
     */
    private void saveSessionToRedis(ConsultSession session) {
        if (session == null || session.getSessionId() == null) {
            return;
        }

        RLock lock = getSessionLock(session.getSessionId());
        try {
            // 尝试获取锁，等待5秒，10秒后自动释放
            if (lock.tryLock(Constants.AIConstants.LOCK_WAIT_TIME, Constants.AIConstants.LOCK_LEASE_TIME, TimeUnit.SECONDS)) {
                try {
                    RMap<String, Object> sessionMap = getSessionMap(session.getSessionId());
                    sessionMap.put("sessionId", session.getSessionId());
                    sessionMap.put("patientId", session.getPatientId());
                    Integer version = session.getVersion() == null ? 0 : session.getVersion();
                    sessionMap.put("version", version + 1); // 增加版本号
                } finally {
                    lock.unlock();
                }
            } else {
                log.warn("获取会话锁失败: {}", session.getSessionId());
            }
        } catch (InterruptedException e) {
            log.error("保存会话到Redis时被中断: {}", e.getMessage());
            Thread.currentThread().interrupt();
        }
    }
    
    /**
     * 从Redis获取会话（带分布式锁）
     */
    private ConsultSession getSessionFromRedis(String sessionId) {
        if (sessionId == null) {
            return null;
        }

        RLock lock = getSessionLock(sessionId);
        try {
            if (lock.tryLock(Constants.AIConstants.LOCK_WAIT_TIME, Constants.AIConstants.LOCK_LEASE_TIME, TimeUnit.SECONDS)) {
                try {
                    RMap<String, Object> sessionMap = getSessionMap(sessionId);
                    if (sessionMap.isEmpty()) {
                        return null;
                    }

                    return ConsultSession.builder()
                            .sessionId(sessionId)
                            .patientId((Long) sessionMap.get("patientId"))
                            .messageHistory(new ArrayList<>())
                            .version((Integer) sessionMap.getOrDefault("version", 0))
                            .build();
                } finally {
                    lock.unlock();
                }
            } else {
                log.warn("获取会话锁失败: {}", sessionId);
                return null;
            }
        } catch (InterruptedException e) {
            log.error("从Redis获取会话时被中断: {}", e.getMessage());
            Thread.currentThread().interrupt();
            return null;
        }
    }
    
    @Deprecated
    public SseEmitter createSseConnection(AiConsultConnectionRequest request) {
        throw new UnsupportedOperationException("SSE连接模式已废弃，请使用 /appointment/ai-consult/stream");
    }
    
    @Override
    public Flux<String> processAiConsult(AiConsultRequest request) {
        String sessionId = request.getSessionId();
        Long patientId = request.getPatientId();
        String question = request.getQuestion();

        // 验证必要参数
        if (patientId == null) {
            throw new IllegalArgumentException("患者ID不能为空");
        }
        if (question == null || question.trim().isEmpty()) {
            throw new IllegalArgumentException("问题内容不能为空");
        }
        if (question.length() > 2000) {
            throw new BusinessException("问题内容不能超过2000字");
        }
        final String normalizedQuestion = question.trim();

        // 获取或创建会话
        ConsultSession session;
        if (sessionId == null || sessionId.isEmpty()) {
            sessionId = UUID.randomUUID().toString();
            session = ConsultSession.builder()
                    .sessionId(sessionId)
                    .patientId(patientId)
                    .version(0) // 初始化版本号
                    .messageHistory(new ArrayList<>())
                    .build();
        } else {
            session = getSessionFromRedis(sessionId);
            if (session == null) {
                session = getConsultSession(sessionId);
                if (session == null) {
                    throw new IllegalArgumentException("无效的会话ID");
                }
            }

            // 验证会话关联的患者ID是否匹配
            if (!patientId.equals(session.getPatientId())) {
                throw new IllegalArgumentException("会话关联的患者ID与请求不匹配");
            }
        }

        if (session.getVersion() == null) {
            session.setVersion(0);
        }

        saveSessionToRedis(session);
        request.setSessionId(sessionId);

        final String finalSessionId = sessionId;

        // 单患者同时只允许一个进行中的问诊流，防止并发请求刷爆模型额度（值记录持有者 sessionId，TTL 兜底释放）
        String streamLockKey = Constants.RedisKey.AI_CONSULT_RATE_LIMIT + patientId;
        if (!redisService.setNx(streamLockKey, finalSessionId, 60_000L)) {
            throw new BusinessException("上一次问诊仍在回复中，请稍后再试");
        }
        try {
            // 校验并消耗每日问诊配额，超限时释放并发锁并提示
            checkAndConsumeDailyQuota(patientId);
        } catch (RuntimeException e) {
            releaseStreamLock(patientId, finalSessionId);
            throw e;
        }

        // 创建事件通道
        Sinks.Many<AiEvent> eventSink = Sinks.many().multicast().onBackpressureBuffer(256);
        AiEventSinkRegistry.register(finalSessionId, eventSink);
        ToolEventEmitter emitter = new ToolEventEmitter(finalSessionId);
        ToolResultEmitterHolder.set(emitter);

        final LocalDateTime userTime = LocalDateTime.now();
        final long startNanos = System.nanoTime();
        final java.util.concurrent.atomic.AtomicBoolean firstTokenRecorded = new java.util.concurrent.atomic.AtomicBoolean(false);

        // 设置 ThreadLocal 上下文，确保同步 Tool 方法能获取患者ID
        PatientContextHolder.set(patientId, finalSessionId);

        Flux<AiEvent> contentEvents = chatClient.prompt()
                .system(createSystemPrompt())
                .advisors(advisor -> advisor.param(ChatMemory.CONVERSATION_ID, finalSessionId))
                .user(normalizedQuestion)
                .stream()
                .content()
                .map(text -> AiEvent.builder().type("text").content(text).build())
                .doOnNext(event -> {
                    // 记录首字延迟（TTFT）
                    if (firstTokenRecorded.compareAndSet(false, true)) {
                        meterRegistry.timer("ai.consult.ttft").record(Duration.ofNanos(System.nanoTime() - startNanos));
                    }
                })
                .doOnComplete(() -> {
                    Sinks.Many<AiEvent> sink = AiEventSinkRegistry.get(finalSessionId);
                    if (sink != null) {
                        sink.tryEmitNext(AiEvent.builder().type("done").sessionId(finalSessionId).build());
                    }
                    eventSink.tryEmitComplete();
                })
                .contextWrite(ctx -> ctx
                        .put(PatientContext.SESSION_ID_KEY, finalSessionId)
                        .put(PatientContext.PATIENT_ID_KEY, patientId));

        Flux<AiEvent> toolEvents = eventSink.asFlux();

        return Flux.merge(contentEvents, toolEvents)
                .doOnComplete(() -> {
                    updateMemoryCreateTimes(finalSessionId, userTime, LocalDateTime.now());
                    saveConsultRecord(finalSessionId);
                    AiEventSinkRegistry.remove(finalSessionId);
                })
                .doOnError(error -> {
                    log.error("处理AI问诊请求异常: {}", error.getMessage());
                    meterRegistry.counter("ai.consult.errors").increment();
                    updateMemoryCreateTimes(finalSessionId, userTime, null);
                    emitter.emitError(error.getMessage());
                    saveConsultRecord(finalSessionId);
                    AiEventSinkRegistry.remove(finalSessionId);
                })
                .doOnCancel(() -> {
                    log.info("AI问诊流被取消, sessionId: {}", finalSessionId);
                    saveConsultRecord(finalSessionId);
                    AiEventSinkRegistry.remove(finalSessionId);
                })
                .doFinally(signalType -> {
                    // 记录整轮问诊耗时，按结束信号区分结果（complete/error/cancel）
                    meterRegistry.timer("ai.consult.duration", "outcome", signalType.name().toLowerCase())
                            .record(Duration.ofNanos(System.nanoTime() - startNanos));
                    releaseStreamLock(patientId, finalSessionId);
                    PatientContextHolder.clear();
                    ToolResultEmitterHolder.clear();
                })
                .map(event -> {
                    try {
                        return com.alibaba.fastjson2.JSON.toJSONString(event);
                    } catch (Exception e) {
                        return "{\"type\":\"error\",\"message\":\"序列化失败\"}";
                    }
                });
    }
    
    /**
     * 校验并消耗单患者每日问诊配额；Redis 异常时降级放行
     */
    private void checkAndConsumeDailyQuota(Long patientId) {
        AiProperties.Quota quota = aiProperties.getQuota();
        if (quota == null || !quota.isEnabled()) {
            return;
        }
        String quotaKey = Constants.RedisKey.AI_QUOTA_DAILY + patientId + ":" + LocalDate.now();
        long expireMillis = Duration.between(LocalDateTime.now(), LocalDate.now().plusDays(1).atStartOfDay()).toMillis() + 60_000L;
        try {
            long used = redisService.incrWithExpire(quotaKey, expireMillis);
            if (used > quota.getDailyQuestions()) {
                throw new BusinessException("今日AI问诊次数已达上限（" + quota.getDailyQuestions() + "次），请明天再试");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("AI 每日配额检查失败，降级放行: {}", e.getMessage());
        }
    }

    /**
     * 释放患者问诊并发锁（仅当锁仍由当前会话持有时才删除，避免误删后续请求的锁）
     */
    private void releaseStreamLock(Long patientId, String sessionId) {
        try {
            String key = Constants.RedisKey.AI_CONSULT_RATE_LIMIT + patientId;
            String holder = redisService.getValue(key);
            if (sessionId.equals(holder)) {
                redisService.remove(key);
            }
        } catch (Exception e) {
            log.warn("释放AI问诊并发锁失败: patientId={}, sessionId={}", patientId, sessionId, e);
        }
    }

    /**
     * 构建系统提示词。
     * 从 classpath:prompts/system-prompt.st 加载模板，替换日期占位符。
     * 患者身份由系统自动识别（通过 ThreadLocal/Registry），
     * 无需 LLM 传入 patientId 参数，消除越权风险。
     */
    private String createSystemPrompt() {
        String currentDate = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy年M月d日"));
        String currentDateIso = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);

        try {
            org.springframework.core.io.Resource resource =
                    resourceLoader.getResource("classpath:prompts/system-prompt.st");
            String template = new String(resource.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            return template
                    .replace("{{currentDate}}", currentDate)
                    .replace("{{currentDateIso}}", currentDateIso);
        } catch (Exception e) {
            log.error("加载 system-prompt 模板失败，使用默认 Prompt", e);
            return """
                    # AI 医疗助手
                    今天是 %s。
                    您是一位专业、友善的AI医疗助手，服务于仁康医院患者。

                    ## 场景规范
                    1. 症状导诊：先了解详情 → searchKnowledgeBase 检索指南 → listDepartments 核对科室 → 推荐就诊
                    2. 知识问答：searchKnowledgeBase 检索 → 基于引用回答
                    3. 预约管理：操作前确认

                    ## 安全红线
                    不做诊断结论、不给药物剂量、急症建议去急诊科。
                    """.formatted(currentDate);
        }
    }

    /**
     * 从记忆中构建消息历史（保证结构与旧接口一致）
     */
    private List<MessageRecord> buildMessageHistory(String sessionId) {
        List<MessageRecord> history = new ArrayList<>();
        history.add(MessageRecord.builder()
                .role("system")
                .content(createSystemPrompt())
                .createTime(LocalDateTime.now())
                .build());

        List<Message> messages = chatMemoryRepository.findByConversationId(sessionId);
        if (messages == null || messages.isEmpty()) {
            return history;
        }

        for (Message message : messages) {
            if (message == null || message.getMessageType() == MessageType.SYSTEM) {
                continue;
            }
            history.add(MessageRecord.builder()
                    .role(resolveRole(message.getMessageType()))
                    .content(message.getText() == null ? "" : message.getText())
                    .createTime(resolveCreateTime(message))
                    .build());
        }
        return history;
    }

    private String resolveRole(MessageType type) {
        if (type == MessageType.ASSISTANT) {
            return "assistant";
        }
        if (type == MessageType.USER) {
            return "user";
        }
        return "system";
    }

    private LocalDateTime resolveCreateTime(Message message) {
        if (message == null || message.getMetadata() == null) {
            return LocalDateTime.now();
        }
        Object value = message.getMetadata().get(META_CREATE_TIME);
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime;
        }
        if (value instanceof String text) {
            try {
                return LocalDateTime.parse(text, META_TIME_FORMATTER);
            } catch (Exception ignored) {
                return LocalDateTime.now();
            }
        }
        if (value instanceof Long epochMillis) {
            return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(epochMillis), DEFAULT_ZONE);
        }
        return LocalDateTime.now();
    }

    private void updateMemoryCreateTimes(String sessionId, LocalDateTime userTime, LocalDateTime assistantTime) {
        List<Message> messages = chatMemoryRepository.findByConversationId(sessionId);
        if (messages == null || messages.isEmpty()) {
            return;
        }
        int lastUserIndex = findLastIndex(messages, MessageType.USER);
        int lastAssistantIndex = findLastIndex(messages, MessageType.ASSISTANT);
        List<Message> updated = new ArrayList<>(messages.size());
        for (int i = 0; i < messages.size(); i++) {
            Message message = messages.get(i);
            if (message == null) {
                continue;
            }
            Map<String, Object> metadata = new HashMap<>();
            if (message.getMetadata() != null && !message.getMetadata().isEmpty()) {
                metadata.putAll(message.getMetadata());
            }
            if (!metadata.containsKey(META_CREATE_TIME)) {
                LocalDateTime time = LocalDateTime.now();
                if (i == lastUserIndex && userTime != null) {
                    time = userTime;
                } else if (i == lastAssistantIndex && assistantTime != null) {
                    time = assistantTime;
                }
                metadata.put(META_CREATE_TIME, time.format(META_TIME_FORMATTER));
            }
            updated.add(copyMessage(message, metadata));
        }
        if (!updated.isEmpty()) {
            chatMemoryRepository.saveAll(sessionId, updated);
        }
    }

    private int findLastIndex(List<Message> messages, MessageType targetType) {
        if (messages == null || targetType == null) {
            return -1;
        }
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message message = messages.get(i);
            if (message != null && targetType == message.getMessageType()) {
                return i;
            }
        }
        return -1;
    }

    private Message copyMessage(Message message, Map<String, Object> metadata) {
        Objects.requireNonNull(message, "message不能为空");
        String content = message.getText() == null ? "" : message.getText();
        Map<String, Object> safeMetadata = metadata == null ? Map.of() : metadata;
        MessageType type = message.getMessageType();
        if (type == null) {
            return UserMessage.builder().text(content).metadata(safeMetadata).build();
        }
        if (type == MessageType.SYSTEM) {
            return SystemMessage.builder().text(content).metadata(safeMetadata).build();
        }
        if (type == MessageType.ASSISTANT) {
            return new AssistantMessage(content, safeMetadata);
        }
        if (type == MessageType.TOOL) {
            return new AssistantMessage(content, safeMetadata);
        }
        return UserMessage.builder().text(content).metadata(safeMetadata).build();
    }
    
    @Deprecated
    private void sendMessageEvent(String sessionId, String role, String content) {
        // 旧协议已废弃
    }
    
    @Deprecated
    private void sendCompleteEvent(String sessionId) {
        // 旧协议已废弃
    }
    
    @Deprecated
    private void sendErrorEvent(String sessionId, String errorMessage) {
        // 旧协议已废弃
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean saveConsultRecord(String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) {
            return false;
        }

        try {
            // 从Redis获取会话
            ConsultSession session = getSessionFromRedis(sessionId);
            if (session == null) {
                log.error("保存会话记录失败: 会话不存在, sessionId: {}", sessionId);
                return false;
            }

            session.setMessageHistory(buildMessageHistory(sessionId));

            // 将对话历史转换为JSON字符串
            String conversationJson = JSON.toJSONString(session.getMessageHistory());

            // 查询现有记录
            AiConsultRecord record = getById(sessionId);

            boolean saved;
            if (record == null) {
                // 创建新记录
                record = new AiConsultRecord();
                record.setSessionId(sessionId);
                record.setPatientId(session.getPatientId());
                record.setConversation(conversationJson);
                record.setCreateTime(LocalDateTime.now());
                saved = save(record);
            } else {
                // 更新现有记录
                record.setConversation(conversationJson);
                record.setUpdateTime(LocalDateTime.now());
                saved = updateById(record);
            }

            if (!saved) {
                log.error("保存会话记录失败: 数据库操作失败, sessionId: {}", sessionId);
                return false;
            }

            return true;
        } catch (Exception e) {
            log.error("保存对话记录异常: {}", e.getMessage());
            throw new RuntimeException("保存对话记录失败", e);
        }
    }

    @Override
    public AiConsultRecord getLatestByPatientId(Long patientId) {
        if (patientId == null) {
            return null;
        }
        return lambdaQuery()
                .eq(AiConsultRecord::getPatientId, patientId)
                .orderByDesc(AiConsultRecord::getUpdateTime)
                .last("LIMIT 1")
                .one();
    }

    @Override
    public ConsultSession getConsultSession(String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) {
            return null;
        }

        try {
            // 1. 先从 Redis 获取
            ConsultSession session = getSessionFromRedis(sessionId);
            if (session != null) {
                session.setMessageHistory(buildMessageHistory(sessionId));
                return session;
            }

            // 2. Redis 没有，从数据库获取
            AiConsultRecord record = getById(sessionId);
            if (record == null) {
                return null;
            }

            // 3. 构建 ConsultSession
            session = ConsultSession.builder()
                    .sessionId(record.getSessionId())
                    .patientId(record.getPatientId())
                    .version(0)
                    .messageHistory(new ArrayList<>())
                    .build();

            // 4. 解析历史消息（如果有）
            if (record.getConversation() != null && !record.getConversation().isEmpty()) {
                try {
                    List<MessageRecord> history = JSON.parseArray(record.getConversation(), MessageRecord.class);
                    if (history != null) {
                        session.setMessageHistory(history);
                    }
                } catch (Exception e) {
                    log.warn("解析会话历史失败: {}", e.getMessage());
                }
            }

            // 5. 重新缓存到 Redis
            saveSessionToRedis(session);

            log.info("从数据库恢复会话: sessionId={}", sessionId);
            return session;
        } catch (Exception e) {
            log.error("获取对话会话异常: {}", e.getMessage());
            return null;
        }
    }

    @Override
    public List<AiConsultRecord> listSessionsByPatientId(Long patientId) {
        if (patientId == null) {
            return List.of();
        }
        return lambdaQuery()
                .eq(AiConsultRecord::getPatientId, patientId)
                .orderByDesc(AiConsultRecord::getUpdateTime)
                .list();
    }
}
