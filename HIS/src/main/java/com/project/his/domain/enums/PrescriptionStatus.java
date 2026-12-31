package com.project.his.domain.enums;

import com.project.his.exception.BusinessException;
import lombok.Getter;

import java.util.Arrays;

/**
 * 处方状态机
 * <p>
 * 合法流转：草稿 → 已提交 → 已发药；终态不可再变更。
 */
@Getter
public enum PrescriptionStatus {

    DRAFT(0, "草稿"),
    SUBMITTED(1, "已提交"),
    DISPENSED(2, "已发药");

    private final int code;
    private final String desc;

    PrescriptionStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static PrescriptionStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(status -> status.code == code)
                .findFirst()
                .orElse(null);
    }

    public boolean canTransitionTo(PrescriptionStatus target) {
        if (target == null) {
            return false;
        }
        if (this == target) {
            return true;
        }
        return switch (this) {
            case DRAFT -> target == SUBMITTED;
            case SUBMITTED -> target == DISPENSED;
            case DISPENSED -> false;
        };
    }

    public void assertTransitionTo(PrescriptionStatus target) {
        if (!canTransitionTo(target)) {
            throw new BusinessException("处方状态不允许从「" + this.desc + "」变更为「"
                    + (target == null ? "未知" : target.desc) + "」");
        }
    }

    public static String descOf(Integer code) {
        PrescriptionStatus status = fromCode(code);
        return status == null ? "未知" : status.desc;
    }
}
