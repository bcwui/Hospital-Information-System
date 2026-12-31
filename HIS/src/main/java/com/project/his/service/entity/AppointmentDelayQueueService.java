package com.project.his.service.entity;

import com.alibaba.fastjson2.JSON;
import com.project.his.common.Constants;
import com.project.his.config.AppointmentProperties;
import com.project.his.domain.dto.AppointmentDelayTask;
import com.project.his.domain.po.Appointment;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBlockingQueue;
import org.redisson.api.RDelayedQueue;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 预约延迟队列服务（基于 Redisson RDelayedQueue，无需新增 MQ 中间件）：
 * <ul>
 *     <li>预约成功后投递「就诊前提醒」与「超时未就诊自动取消」延迟任务；</li>
 *     <li>取消预约时写入失效标记，消费端同时校验数据库状态兜底；</li>
 *     <li>Redis 异常时仅记录日志，由定时对账任务补偿，不影响主流程。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentDelayQueueService {

    private final RedissonClient redissonClient;
    private final AppointmentProperties appointmentProperties;

    /** 提醒时间已过（如当天/次日临时预约）时立即投递 */
    private static final long IMMEDIATE_DELAY_MS = 5_000L;
    /** 失效标记保留天数（覆盖预约日及之后的延迟任务） */
    private static final long CANCEL_MARKER_TTL_DAYS = 3L;

    private volatile RBlockingQueue<String> reminderBlockingQueue;
    private volatile RBlockingQueue<String> expireBlockingQueue;
    private volatile RDelayedQueue<String> reminderDelayedQueue;
    private volatile RDelayedQueue<String> expireDelayedQueue;

    public boolean isEnabled() {
        return appointmentProperties.getReminder().isEnabled();
    }

    /**
     * 预约成功后投递提醒与超时取消任务
     */
    public void scheduleAppointmentTasks(Appointment appointment) {
        if (!isEnabled() || appointment == null || appointment.getAppointmentId() == null
                || appointment.getAppointmentDate() == null) {
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            LocalDate appointmentDate = appointment.getAppointmentDate();

            if (!appointmentDate.isBefore(LocalDate.now())) {
                // 提醒时间：就诊日 08:00 提前 advanceHours（默认 24 小时，即前一天 08:00）
                LocalDateTime remindAt = appointmentDate.atTime(8, 0)
                        .minusHours(appointmentProperties.getReminder().getAdvanceHours());
                long delayMillis = remindAt.isAfter(now)
                        ? Duration.between(now, remindAt).toMillis()
                        : IMMEDIATE_DELAY_MS;
                enqueue(Constants.RedisKey.APPOINTMENT_DELAY_REMINDER,
                        buildTask(appointment, AppointmentDelayTask.TYPE_REMINDER), delayMillis);
            }

            // 超时自动取消时间：就诊日次日 00:00
            LocalDateTime expireAt = appointmentDate.plusDays(1).atStartOfDay();
            if (expireAt.isAfter(now)) {
                enqueue(Constants.RedisKey.APPOINTMENT_DELAY_EXPIRE,
                        buildTask(appointment, AppointmentDelayTask.TYPE_EXPIRE),
                        Duration.between(now, expireAt).toMillis());
            }
            log.info("预约延迟任务已投递: appointmentId={}, date={}, timeSlot={}",
                    appointment.getAppointmentId(), appointmentDate, appointment.getTimeSlot());
        } catch (Exception e) {
            log.warn("投递预约延迟任务失败，将由定时对账任务补偿: appointmentId={}, error={}",
                    appointment.getAppointmentId(), e.getMessage());
        }
    }

    /**
     * 取消预约时写入失效标记
     */
    public void cancelTasks(Long appointmentId) {
        if (appointmentId == null) {
            return;
        }
        try {
            redissonClient.<String>getBucket(cancelMarkerKey(appointmentId), StringCodec.INSTANCE)
                    .set("1", CANCEL_MARKER_TTL_DAYS, TimeUnit.DAYS);
        } catch (Exception e) {
            log.warn("写入预约延迟任务失效标记失败: appointmentId={}, error={}", appointmentId, e.getMessage());
        }
    }

    /**
     * 判断预约延迟任务是否已标记失效
     */
    public boolean isCancelled(Long appointmentId) {
        if (appointmentId == null) {
            return false;
        }
        try {
            return redissonClient.<String>getBucket(cancelMarkerKey(appointmentId), StringCodec.INSTANCE).isExists();
        } catch (Exception e) {
            log.warn("读取预约延迟任务失效标记失败: appointmentId={}, error={}", appointmentId, e.getMessage());
            return false;
        }
    }

    /**
     * 重新投递任务（消费失败重试）
     */
    public void requeue(String queueName, AppointmentDelayTask task, long delayMillis) {
        if (task == null) {
            return;
        }
        try {
            enqueue(queueName, task, delayMillis);
        } catch (Exception e) {
            log.error("重新投递预约延迟任务失败: queue={}, appointmentId={}, error={}",
                    queueName, task.getAppointmentId(), e.getMessage());
        }
    }

    public String pollReminder(long timeout, TimeUnit unit) throws InterruptedException {
        return getReminderBlockingQueue().poll(timeout, unit);
    }

    public String pollExpire(long timeout, TimeUnit unit) throws InterruptedException {
        return getExpireBlockingQueue().poll(timeout, unit);
    }

    private void enqueue(String queueName, AppointmentDelayTask task, long delayMillis) {
        RDelayedQueue<String> delayedQueue = getDelayedQueue(queueName);
        delayedQueue.offer(JSON.toJSONString(task), Math.max(delayMillis, 1_000L), TimeUnit.MILLISECONDS);
    }

    private AppointmentDelayTask buildTask(Appointment appointment, String type) {
        return AppointmentDelayTask.builder()
                .taskId(UUID.randomUUID().toString())
                .appointmentId(appointment.getAppointmentId())
                .patientId(appointment.getPatientId())
                .doctorId(appointment.getDoctorId())
                .scheduleId(appointment.getScheduleId())
                .appointmentDate(appointment.getAppointmentDate())
                .timeSlot(appointment.getTimeSlot())
                .type(type)
                .retryCount(0)
                .createdAt(System.currentTimeMillis())
                .build();
    }

    private String cancelMarkerKey(Long appointmentId) {
        return Constants.RedisKey.APPOINTMENT_DELAY_CANCEL + appointmentId;
    }

    private RBlockingQueue<String> getReminderBlockingQueue() {
        if (reminderBlockingQueue == null) {
            synchronized (this) {
                if (reminderBlockingQueue == null) {
                    reminderBlockingQueue = redissonClient.getBlockingQueue(
                            Constants.RedisKey.APPOINTMENT_DELAY_REMINDER, StringCodec.INSTANCE);
                }
            }
        }
        return reminderBlockingQueue;
    }

    private RBlockingQueue<String> getExpireBlockingQueue() {
        if (expireBlockingQueue == null) {
            synchronized (this) {
                if (expireBlockingQueue == null) {
                    expireBlockingQueue = redissonClient.getBlockingQueue(
                            Constants.RedisKey.APPOINTMENT_DELAY_EXPIRE, StringCodec.INSTANCE);
                }
            }
        }
        return expireBlockingQueue;
    }

    private RDelayedQueue<String> getDelayedQueue(String queueName) {
        if (Constants.RedisKey.APPOINTMENT_DELAY_REMINDER.equals(queueName)) {
            if (reminderDelayedQueue == null) {
                synchronized (this) {
                    if (reminderDelayedQueue == null) {
                        reminderDelayedQueue = redissonClient.getDelayedQueue(getReminderBlockingQueue());
                    }
                }
            }
            return reminderDelayedQueue;
        }
        if (expireDelayedQueue == null) {
            synchronized (this) {
                if (expireDelayedQueue == null) {
                    expireDelayedQueue = redissonClient.getDelayedQueue(getExpireBlockingQueue());
                }
            }
        }
        return expireDelayedQueue;
    }
}
