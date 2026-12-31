package com.project.his.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.project.his.domain.enums.AppointmentStatus;
import com.project.his.domain.po.Appointment;
import com.project.his.service.business.IAppointmentReminderBizService;
import com.project.his.service.entity.IAppointmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * 预约定时对账任务：
 * 延迟队列（Batch 2）为主链路，本任务作为兜底补偿，与延迟消费共用幂等逻辑，避免重复提醒/重复取消。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AppointmentReminderTask {

    private final IAppointmentService appointmentService;
    private final IAppointmentReminderBizService appointmentReminderBizService;

    /** 每天凌晨1点，兜底取消过期未就诊的预约并释放排班名额 */
    @Scheduled(cron = "0 0 1 * * ?")
    public void cancelOverdueAppointments() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        log.info("开始扫描过期预约: date <= {}", yesterday);

        LambdaQueryWrapper<Appointment> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.le(Appointment::getAppointmentDate, yesterday)
                .eq(Appointment::getStatus, AppointmentStatus.PENDING.getCode());
        List<Appointment> overdueAppointments = appointmentService.list(queryWrapper);

        if (overdueAppointments.isEmpty()) {
            log.info("无过期预约需要处理");
            return;
        }

        int cancelled = 0;
        for (Appointment apt : overdueAppointments) {
            try {
                if (appointmentReminderBizService.cancelOverdueIfPending(apt)) {
                    cancelled++;
                }
            } catch (Exception e) {
                log.warn("取消过期预约失败: appointmentId={}, error={}",
                        apt.getAppointmentId(), e.getMessage());
            }
        }
        log.info("过期预约处理完成: 总数={}, 已取消={}", overdueAppointments.size(), cancelled);
    }

    /** 每天18点，兜底发送次日预约提醒（与延迟队列共用去重标记） */
    @Scheduled(cron = "0 0 18 * * ?")
    public void sendAppointmentReminders() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        log.info("开始发送次日预约提醒（对账补偿）: date={}", tomorrow);

        LambdaQueryWrapper<Appointment> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Appointment::getAppointmentDate, tomorrow)
                .eq(Appointment::getStatus, AppointmentStatus.PENDING.getCode());
        List<Appointment> appointments = appointmentService.list(queryWrapper);

        int sent = 0;
        for (Appointment apt : appointments) {
            try {
                if (appointmentReminderBizService.sendReminderIfPending(apt)) {
                    sent++;
                }
            } catch (Exception e) {
                log.warn("发送预约提醒失败: appointmentId={}, error={}", apt.getAppointmentId(), e.getMessage());
            }
        }
        log.info("次日预约提醒对账完成: 待提醒={}, 实际发送={}", appointments.size(), sent);
    }
}
