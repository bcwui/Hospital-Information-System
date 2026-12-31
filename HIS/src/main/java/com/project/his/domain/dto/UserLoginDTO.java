package com.project.his.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户登录DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserLoginDTO {
    
    /**
     * 登录账号（用户名或邮箱）
     */
    @NotBlank(message = "账号不能为空")
    @Size(max = 64, message = "账号长度不能超过64位")
    private String account;
    
    /**
     * 密码
     */
    @NotBlank(message = "密码不能为空")
    private String password;
    
    /**
     * 是否记住我（默认为false）
     */
    private Boolean rememberMe = false;
} 