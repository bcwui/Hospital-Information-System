package com.project.his.domain.enums;

import com.project.his.exception.BusinessException;
import lombok.Getter;

import java.util.Arrays;

/**
 * 预约状态机
 * <p>
 * 合法流转：待就诊 → 已完成 / 已取消 / 已爽约；终态不可再变更。
 */
@Getter
public enum AppointmentStatus {

    PENDING(0, "待就诊"),
    VISITED(1, "已完成"),
    CANCELLED(2, "已取消"),
    NO_SHOW(3, "已爽约");

    private final int code;
    private final String desc;

    AppointmentStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static AppointmentStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(status -> status.code == code)
                .findFirst()
                .orElse(null);
    }

    /**
     * 判断当前状态是否允许流转到目标状态（相同状态视为幂等，允许）
     */
    public boolean canTransitionTo(AppointmentStatus target) {
        if (target == null) {
            return false;
        }
        if (this == target) {
            return true;
        }
        return this == PENDING && (target == VISITED || target == CANCELLED || target == NO_SHOW);
    }

    /**
     * 校验状态流转，非法时抛出业务异常
     */
    public void assertTransitionTo(AppointmentStatus target) {
        if (!canTransitionTo(target)) {
            throw new BusinessException("预约状态不允许从「" + this.desc + "」变更为「"
                    + (target == null ? "未知" : target.desc) + "」");
        }
    }

    public static String descOf(Integer code) {
        AppointmentStatus status = fromCode(code);
        return status == null ? "未知" : status.desc;
    }
}
