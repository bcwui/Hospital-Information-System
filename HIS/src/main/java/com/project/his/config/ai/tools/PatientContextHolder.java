package com.project.his.config.ai.tools;

import com.alibaba.ttl.TransmittableThreadLocal;

/**
 * 患者上下文持有者 — 使用阿里 TransmittableThreadLocal。
 * <p>
 * TTL 在线程池（包括 Reactor boundedElastic）场景下自动传递上下文，
 * 配合 {@code Schedulers.setExecutorServiceDecorator} 实现。
 * 若 TTL 未能跨线程传递，工具层会按 sessionId 从 Redis 会话中解析患者ID，
 * 不再依赖单机静态内存注册表，多实例部署同样安全。
 */
public class PatientContextHolder {

    private static final TransmittableThreadLocal<Long> PATIENT_ID = new TransmittableThreadLocal<>();
    private static final TransmittableThreadLocal<String> SESSION_ID = new TransmittableThreadLocal<>();

    public static void set(Long patientId, String sessionId) {
        PATIENT_ID.set(patientId);
        SESSION_ID.set(sessionId);
    }

    public static Long getPatientId() {
        return PATIENT_ID.get();
    }

    public static String getSessionId() {
        return SESSION_ID.get();
    }

    public static void clear() {
        PATIENT_ID.remove();
        SESSION_ID.remove();
    }

    private PatientContextHolder() {}
}
