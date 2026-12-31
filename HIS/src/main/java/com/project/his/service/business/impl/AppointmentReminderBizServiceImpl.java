package com.project.his.service.business.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.project.his.common.Constants;
import com.project.his.domain.enums.AppointmentStatus;
import com.project.his.domain.po.Appointment;
import com.project.his.domain.po.Doctor;
import com.project.his.domain.po.Patient;
import com.project.his.domain.po.Schedule;
import com.project.his.domain.po.User;
import com.project.his.service.business.IAppointmentReminderBizService;
import com.project.his.service.business.INotificationBizService;
import com.project.his.service.entity.AppointmentDelayQueueService;
import com.project.his.service.entity.IAppointmentService;
import com.project.his.service.entity.IDoctorService;
import com.project.his.service.entity.IPatientService;
import com.project.his.service.entity.IScheduleService;
import com.project.his.service.entity.IUserService;
import com.project.his.utils.redis.IRedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 预约提醒与超时取消业务实现：
 * 延迟队列消费与定时对账任务共用同一套幂等逻辑，避免重复提醒/重复取消。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentReminderBizServiceImpl implements IAppointmentReminderBizService {

    private final IAppointmentService appointmentService;
    private final IPatientService patientService;
    private final IDoctorService doctorService;
    private final IUserService userService;
    private final IScheduleService scheduleService;
    private final INotificationBizService notificationBizService;
    private final IRedisService redisService;
    private final AppointmentDelayQueueService appointmentDelayQueueService;

    /** 提醒去重标记保留 3 天，覆盖延迟任务与次日定时补偿 */
    private static final long REMINDER_DEDUP_TTL_MS = 3 * 24 * 3600_000L;

    @Override
    public boolean sendReminderIfPending(Appointment appointment) {
        if (appointment == null || appointment.getAppointmentId() == null) {
            return false;
        }
        if (AppointmentStatus.fromCode(appointment.getStatus()) != AppointmentStatus.PENDING) {
            return false;
        }
        if (appointmentDelayQueueService.isCancelled(appointment.getAppointmentId())) {
            log.info("预约已标记取消，跳过提醒: appointmentId={}", appointment.getAppointmentId());
            return false;
        }
        LocalDate today = LocalDate.now();
        if (appointment.getAppointmentDate() == null || appointment.getAppointmentDate().isBefore(today)) {
            return false;
        }
        // 幂等去重：延迟队列与定时补偿任务只发送一次
        if (!markReminderSent(appointment.getAppointmentId())) {
            log.info("预约提醒已发送过，跳过重复提醒: appointmentId={}", appointment.getAppointmentId());
            return false;
        }
        try {
            Patient patient = patientService.getById(appointment.getPatientId());
            if (patient == null) {
                releaseReminderSent(appointment.getAppointmentId());
                return false;
            }
            User user = userService.getById(patient.getUserId());
            if (user == null) {
                releaseReminderSent(appointment.getAppointmentId());
                return false;
            }
            Doctor doctor = doctorService.getById(appointment.getDoctorId());
            String doctorName = doctor != null ? doctor.getName() : "医生";
            String content = "您预约的就诊日期为 " + appointment.getAppointmentDate()
                    + "，医生：" + doctorName + "，时间段：" + appointment.getTimeSlot() + "，请按时就诊。";
            notificationBizService.sendAppointmentNotification(
                    user.getId(), "预约提醒", content, appointment.getAppointmentId());
            log.info("预约提醒已发送: userId={}, appointmentId={}", user.getId(), appointment.getAppointmentId());
            return true;
        } catch (Exception e) {
            // 发送失败时释放去重标记，允许后续重试/定时补偿补发
            releaseReminderSent(appointment.getAppointmentId());
            log.warn("发送预约提醒失败: appointmentId={}, error={}",
                    appointment.getAppointmentId(), e.getMessage());
            return false;
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancelOverdueIfPending(Appointment appointment) {
        if (appointment == null || appointment.getAppointmentId() == null) {
            return false;
        }
        if (AppointmentStatus.fromCode(appointment.getStatus()) != AppointmentStatus.PENDING) {
            return false;
        }
        // 仅取消已过期（预约日期早于今天）的预约
        if (appointment.getAppointmentDate() == null || !appointment.getAppointmentDate().isBefore(LocalDate.now())) {
            return false;
        }

        // 条件更新（CAS）：仅待就诊状态可取消，防止并发重复释放名额
        LambdaUpdateWrapper<Appointment> appointmentUpdate = new LambdaUpdateWrapper<>();
        appointmentUpdate.eq(Appointment::getAppointmentId, appointment.getAppointmentId())
                .eq(Appointment::getStatus, AppointmentStatus.PENDING.getCode())
                .set(Appointment::getStatus, AppointmentStatus.CANCELLED.getCode())
                .set(Appointment::getUpdateTime, LocalDateTime.now());
        if (!appointmentService.update(appointmentUpdate)) {
            log.info("过期预约状态已变更，跳过处理: appointmentId={}", appointment.getAppointmentId());
            return false;
        }

        // 释放排班名额
        if (appointment.getScheduleId() != null) {
            LambdaUpdateWrapper<Schedule> scheduleUpdate = new LambdaUpdateWrapper<>();
            scheduleUpdate.eq(Schedule::getScheduleId, appointment.getScheduleId())
                    .gt(Schedule::getCurrentPatients, 0)
                    .setSql("current_patients = current_patients - 1");
            scheduleService.update(scheduleUpdate);
        }

        // 通知患者（通知失败不影响取消结果）
        try {
            Patient patient = patientService.getById(appointment.getPatientId());
            if (patient != null) {
                User user = userService.getById(patient.getUserId());
                if (user != null) {
                    Doctor doctor = doctorService.getById(appointment.getDoctorId());
                    String doctorName = doctor != null ? doctor.getName() : "医生";
                    notificationBizService.sendAppointmentNotification(
                            user.getId(),
                            "预约已取消",
                            "您" + appointment.getAppointmentDate() + "预约的" + doctorName
                                    + "医生（" + appointment.getTimeSlot() + "）因超时未就诊已自动取消。",
                            appointment.getAppointmentId());
                }
            }
        } catch (Exception e) {
            log.warn("发送过期取消通知失败: appointmentId={}, error={}",
                    appointment.getAppointmentId(), e.getMessage());
        }

        appointmentDelayQueueService.cancelTasks(appointment.getAppointmentId());
        log.info("过期预约已自动取消: appointmentId={}, date={}, timeSlot={}",
                appointment.getAppointmentId(), appointment.getAppointmentDate(), appointment.getTimeSlot());
        return true;
    }

    private boolean markReminderSent(Long appointmentId) {
        String key = Constants.RedisKey.APPOINTMENT_REMINDER_DEDUP + appointmentId;
        try {
            return Boolean.TRUE.equals(redisService.setNx(key, "1", REMINDER_DEDUP_TTL_MS));
        } catch (Exception e) {
            log.warn("预约提醒去重标记异常，降级继续发送: appointmentId={}, error={}", appointmentId, e.getMessage());
            return true;
        }
    }

    private void releaseReminderSent(Long appointmentId) {
        try {
            redisService.remove(Constants.RedisKey.APPOINTMENT_REMINDER_DEDUP + appointmentId);
        } catch (Exception e) {
            log.warn("释放预约提醒去重标记失败: appointmentId={}, error={}", appointmentId, e.getMessage());
        }
    }
}
