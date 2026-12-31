package com.project.his.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDate;

/**
 * 预约延迟队列任务消息体（JSON 序列化后存入 Redisson 延迟队列）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppointmentDelayTask implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 就诊前提醒 */
    public static final String TYPE_REMINDER = "REMINDER";
    /** 超时未就诊自动取消 */
    public static final String TYPE_EXPIRE = "EXPIRE";

    private String taskId;
    private Long appointmentId;
    private Long patientId;
    private Long doctorId;
    private Long scheduleId;
    private LocalDate appointmentDate;
    private String timeSlot;
    /** REMINDER / EXPIRE */
    private String type;
    /** 消费失败重试次数 */
    private Integer retryCount;
    private Long createdAt;
}
