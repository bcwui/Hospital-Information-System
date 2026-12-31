package com.project.his.task;

import com.alibaba.fastjson2.JSON;
import com.project.his.common.Constants;
import com.project.his.domain.dto.AppointmentDelayTask;
import com.project.his.domain.po.Appointment;
import com.project.his.service.business.IAppointmentReminderBizService;
import com.project.his.service.entity.AppointmentDelayQueueService;
import com.project.his.service.entity.IAppointmentService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 预约延迟队列消费者：
 * 后台守护线程轮询 Redisson 延迟队列（到点后由 Redisson 移入目标阻塞队列），
 * 支持本地失败重试（重新投递延迟队列）与优雅停机。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AppointmentDelayConsumer {

    private final AppointmentDelayQueueService delayQueueService;
    private final IAppointmentService appointmentService;
    private final IAppointmentReminderBizService appointmentReminderBizService;

    /** 消费失败本地重试上限 */
    static final int MAX_RETRY = 3;
    /** 重试延迟（毫秒） */
    static final long RETRY_DELAY_MS = 30_000L;
    /** 轮询等待时间（毫秒） */
    private static final long POLL_TIMEOUT_MS = 500L;

    private volatile boolean running = false;
    private Thread worker;

    @PostConstruct
    public void start() {
        if (!delayQueueService.isEnabled()) {
            log.info("预约延迟队列消费未启用（app.appointment.reminder.enabled=false），仅保留定时对账任务");
            return;
        }
        running = true;
        worker = new Thread(this::consumeLoop, "appointment-delay-consumer");
        worker.setDaemon(true);
        worker.start();
        log.info("预约延迟队列消费者已启动");
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
            try {
                worker.join(5_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        log.info("预约延迟队列消费者已停止");
    }

    private void consumeLoop() {
        while (running) {
            try {
                String reminderPayload = delayQueueService.pollReminder(POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                if (reminderPayload != null) {
                    handle(reminderPayload, Constants.RedisKey.APPOINTMENT_DELAY_REMINDER);
                }
                String expirePayload = delayQueueService.pollExpire(POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                if (expirePayload != null) {
                    handle(expirePayload, Constants.RedisKey.APPOINTMENT_DELAY_EXPIRE);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.warn("预约延迟队列消费循环异常，1秒后重试: {}", e.getMessage());
                try {
                    Thread.sleep(1_000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    /**
     * 处理单条消息：解析失败直接丢弃；业务异常时按 retryCount 重新投递，超过上限记录错误日志
     */
    void handle(String payload, String queueName) {
        AppointmentDelayTask task;
        try {
            task = JSON.parseObject(payload, AppointmentDelayTask.class);
        } catch (Exception e) {
            log.error("预约延迟任务消息格式非法，丢弃: payload={}", payload);
            return;
        }
        if (task == null || task.getAppointmentId() == null || task.getType() == null) {
            log.warn("预约延迟任务缺少必要字段，丢弃: payload={}", payload);
            return;
        }
        try {
            process(task);
        } catch (Exception e) {
            int retryCount = task.getRetryCount() == null ? 0 : task.getRetryCount();
            if (retryCount < MAX_RETRY) {
                task.setRetryCount(retryCount + 1);
                log.warn("预约延迟任务处理失败，准备第 {} 次重试: type={}, appointmentId={}, error={}",
                        retryCount + 1, task.getType(), task.getAppointmentId(), e.getMessage());
                delayQueueService.requeue(queueName, task, RETRY_DELAY_MS);
            } else {
                log.error("预约延迟任务处理失败且超过最大重试次数，丢弃: type={}, appointmentId={}",
                        task.getType(), task.getAppointmentId(), e);
            }
        }
    }

    private void process(AppointmentDelayTask task) {
        Appointment appointment = appointmentService.getById(task.getAppointmentId());
        if (appointment == null) {
            log.info("预约不存在，跳过延迟任务: appointmentId={}", task.getAppointmentId());
            return;
        }
        if (AppointmentDelayTask.TYPE_REMINDER.equals(task.getType())) {
            appointmentReminderBizService.sendReminderIfPending(appointment);
        } else if (AppointmentDelayTask.TYPE_EXPIRE.equals(task.getType())) {
            appointmentReminderBizService.cancelOverdueIfPending(appointment);
        } else {
            log.warn("未知的预约延迟任务类型，忽略: type={}, appointmentId={}",
                    task.getType(), task.getAppointmentId());
        }
    }
}
