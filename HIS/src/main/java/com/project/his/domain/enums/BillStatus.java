package com.project.his.domain.enums;

import com.project.his.exception.BusinessException;
import lombok.Getter;

import java.util.Arrays;

/**
 * 账单状态机
 * <p>
 * 合法流转：未支付 → 部分支付 / 已支付；部分支付 → 已支付；已支付 → 已退款。
 */
@Getter
public enum BillStatus {

    UNPAID(0, "未支付"),
    PARTIAL(1, "部分支付"),
    PAID(2, "已支付"),
    REFUNDED(3, "已退款");

    private final int code;
    private final String desc;

    BillStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static BillStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(status -> status.code == code)
                .findFirst()
                .orElse(null);
    }

    public boolean canTransitionTo(BillStatus target) {
        if (target == null) {
            return false;
        }
        if (this == target) {
            return true;
        }
        return switch (this) {
            case UNPAID -> target == PARTIAL || target == PAID;
            case PARTIAL -> target == PAID;
            case PAID -> target == REFUNDED;
            case REFUNDED -> false;
        };
    }

    public void assertTransitionTo(BillStatus target) {
        if (!canTransitionTo(target)) {
            throw new BusinessException("账单状态不允许从「" + this.desc + "」变更为「"
                    + (target == null ? "未知" : target.desc) + "」");
        }
    }

    public static String descOf(Integer code) {
        BillStatus status = fromCode(code);
        return status == null ? "未知" : status.desc;
    }
}
