package com.project.his.config.ai.tools;

import com.project.his.common.Constants;
import com.project.his.config.ai.event.ToolEventEmitter;
import com.project.his.domain.enums.AppointmentStatus;
import com.project.his.domain.po.Doctor;
import com.project.his.domain.po.Schedule;
import com.project.his.domain.vo.AppointmentVO;
import com.project.his.service.business.IRegistrationService;
import com.project.his.service.entity.IDoctorService;
import com.project.his.service.entity.IScheduleService;
import com.project.his.utils.redis.IRedisService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 预约挂号工具（需要鉴权）
 * <p>
 * 患者ID获取：系统提示词不再注入 patientId，患者身份由当前登录态写入
 * {@link PatientContextHolder}（TTL），工具层只从上下文获取；
 * TTL 未传递时按 sessionId 从 Redis 会话中解析，多实例部署同样安全。
 * 全部方法为同步方法，确保在 Spring AI 1.0.3 streaming 模式下可靠执行。
 */
@Slf4j
@Component
public class AppointmentTools {

    private final IRegistrationService registrationService;
    private final IScheduleService scheduleService;
    private final IDoctorService doctorService;
    private final IRedisService redisService;

    public AppointmentTools(IRegistrationService registrationService,
                            IScheduleService scheduleService,
                            IDoctorService doctorService,
                            IRedisService redisService) {
        this.registrationService = registrationService;
        this.scheduleService = scheduleService;
        this.doctorService = doctorService;
        this.redisService = redisService;
    }

    /**
     * 解析患者ID。只从系统上下文获取，不接受 LLM 传入的 patientId
     * （安全加固：患者身份由系统自动识别，杜绝越权操作他人预约）。
     */
    private Long resolvePatientId() {
        // 1. TransmittableThreadLocal（同线程 / 线程池传递场景）
        Long patientId = PatientContextHolder.getPatientId();
        if (patientId != null && patientId > 0) {
            return patientId;
        }

        // 2. TTL 未传递时，按 sessionId 从 Redis 会话中解析（多实例部署同样适用）
        String sessionId = PatientContextHolder.getSessionId();
        if (sessionId != null) {
            try {
                Object value = redisService.<String, Object>getMap(
                        Constants.RedisKey.AI_CONSULT_SESSION + sessionId).get("patientId");
                if (value instanceof Number number && number.longValue() > 0) {
                    log.info("通过 Redis 会话解析 patientId={}, sessionId={}", number.longValue(), sessionId);
                    return number.longValue();
                }
            } catch (Exception e) {
                log.warn("从 Redis 会话解析 patientId 失败, sessionId={}", sessionId, e);
            }
        }

        log.error("无法获取 patientId，上下文与 Redis 会话均不可用");
        return null;
    }

    /**
     * 查询当前患者的预约记录
     */
    @Tool(description = "查询当前患者的预约挂号记录，可按状态筛选：0-待就诊，1-已就诊，2-已取消。患者身份由系统自动识别。")
    public String getMyAppointments(
            @ToolParam(description = "预约状态筛选，可选值：0-待就诊，1-已就诊，2-已取消，不传则查询全部") Integer status) {

        ToolEventEmitter emitter = ToolResultEmitterHolder.get();
        if (emitter != null) {
            emitter.emitToolCall("getMyAppointments", null);
        }

        Long resolvedId = resolvePatientId();
        if (resolvedId == null) {
            if (emitter != null) {
                emitter.emitToolResult("getMyAppointments", false);
            }
            return "无法获取当前患者信息，请确保已登录。如果问题持续，请刷新页面重新进入。";
        }

        log.info("AI调用工具: getMyAppointments, patientId={}, status={}", resolvedId, status);

        try {
            List<AppointmentVO> appointments = registrationService.getPatientAppointmentVOs(resolvedId, status);
            if (appointments == null || appointments.isEmpty()) {
                String statusDesc = getStatusDesc(status);
                if (emitter != null) {
                    emitter.emitToolResult("getMyAppointments", true);
                }
                return "您当前没有" + statusDesc + "的预约记录";
            }

            StringBuilder sb = new StringBuilder("您的预约记录：\n");
            for (AppointmentVO vo : appointments) {
                sb.append("- 预约ID: ").append(vo.getAppointmentId())
                        .append("，医生: ").append(vo.getDoctorName())
                        .append("，日期: ").append(vo.getAppointmentDate())
                        .append(" ").append(vo.getTimeSlot())
                        .append("，状态: ").append(getStatusDesc(vo.getStatus()))
                        .append("\n");
            }
            if (emitter != null) {
                emitter.emitToolResult("getMyAppointments", true);
            }
            return sb.toString();
        } catch (Exception e) {
            log.error("查询预约记录失败", e);
            if (emitter != null) {
                emitter.emitToolResult("getMyAppointments", false);
            }
            return "查询预约记录失败：" + e.getMessage();
        }
    }

    /**
     * 为当前患者创建预约
     */
    @Tool(description = "为当前患者创建预约挂号。患者身份由系统自动识别，scheduleId 从排班查询结果获取。")
    public String createAppointment(
            @ToolParam(description = "排班ID，可通过查询医生排班获取") Long scheduleId) {

        ToolEventEmitter emitter = ToolResultEmitterHolder.get();
        if (emitter != null) {
            emitter.emitToolCall("createAppointment", null);
        }

        if (scheduleId == null) {
            if (emitter != null) {
                emitter.emitToolResult("createAppointment", true);
            }
            return "请提供排班ID";
        }

        Long resolvedId = resolvePatientId();
        if (resolvedId == null) {
            if (emitter != null) {
                emitter.emitToolResult("createAppointment", false);
            }
            return "无法获取当前患者信息，请确保已登录。如果问题持续，请刷新页面重新进入。";
        }

        log.info("AI调用工具: createAppointment, patientId={}, scheduleId={}", resolvedId, scheduleId);

        Schedule schedule = scheduleService.getById(scheduleId);
        if (schedule == null) {
            if (emitter != null) {
                emitter.emitToolResult("createAppointment", true);
            }
            return "排班不存在，请确认排班ID是否正确";
        }

        int remaining = schedule.getMaxPatients() - schedule.getCurrentPatients();
        if (remaining <= 0) {
            if (emitter != null) {
                emitter.emitToolResult("createAppointment", true);
            }
            return "该排班已满，无法预约";
        }

        try {
            AppointmentVO vo = registrationService.createAppointmentVO(resolvedId, scheduleId, 0);
            Doctor doctor = doctorService.getById(schedule.getDoctorId());
            String doctorName = doctor != null ? doctor.getName() : "未知医生";

            if (emitter != null) {
                emitter.emitToolResult("createAppointment", true);
            }
            return "预约成功！\n" +
                    "预约ID: " + vo.getAppointmentId() + "\n" +
                    "医生: " + doctorName + "\n" +
                    "日期: " + vo.getAppointmentDate() + " " + vo.getTimeSlot() + "\n" +
                    "请按时就诊，如需取消请提前操作。";
        } catch (Exception e) {
            log.error("创建预约失败", e);
            if (emitter != null) {
                emitter.emitToolResult("createAppointment", false);
            }
            return "预约失败：" + e.getMessage();
        }
    }

    /**
     * 取消当前患者的预约
     */
    @Tool(description = "取消当前患者的预约挂号。患者身份由系统自动识别，appointmentId 从预约记录中获取。")
    public String cancelAppointment(
            @ToolParam(description = "要取消的预约ID") Long appointmentId) {

        ToolEventEmitter emitter = ToolResultEmitterHolder.get();
        if (emitter != null) {
            emitter.emitToolCall("cancelAppointment", null);
        }

        if (appointmentId == null) {
            if (emitter != null) {
                emitter.emitToolResult("cancelAppointment", true);
            }
            return "请提供要取消的预约ID";
        }

        Long resolvedId = resolvePatientId();
        if (resolvedId == null) {
            if (emitter != null) {
                emitter.emitToolResult("cancelAppointment", false);
            }
            return "无法获取当前患者信息，请确保已登录。如果问题持续，请刷新页面重新进入。";
        }

        log.info("AI调用工具: cancelAppointment, patientId={}, appointmentId={}", resolvedId, appointmentId);

        try {
            boolean result = registrationService.cancelAppointment(appointmentId, resolvedId);
            if (emitter != null) {
                emitter.emitToolResult("cancelAppointment", result);
            }
            if (result) {
                return "预约已成功取消（预约ID: " + appointmentId + "）";
            } else {
                return "取消预约失败，请确认预约ID是否正确，且预约状态为待就诊";
            }
        } catch (Exception e) {
            log.error("取消预约失败", e);
            if (emitter != null) {
                emitter.emitToolResult("cancelAppointment", false);
            }
            return "取消预约失败：" + e.getMessage();
        }
    }

    private String getStatusDesc(Integer status) {
        if (status == null) {
            return "";
        }
        return AppointmentStatus.descOf(status);
    }
}
