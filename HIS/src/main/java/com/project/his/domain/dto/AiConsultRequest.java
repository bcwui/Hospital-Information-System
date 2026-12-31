package com.project.his.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * AI问诊请求DTO，用于接收前端的问诊请求
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiConsultRequest {
    /**
     * 患者ID
     */
    private Long patientId;

    /**
     * 会话ID，首次对话为空
     */
    @Size(max = 64, message = "会话ID长度不能超过64位")
    private String sessionId;

    /**
     * 用户问题内容
     */
    @NotBlank(message = "问题内容不能为空")
    @Size(max = 2000, message = "问题内容不能超过2000字")
    private String question;
} 