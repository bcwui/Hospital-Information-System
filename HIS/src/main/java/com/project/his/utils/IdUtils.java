package com.project.his.utils;

import java.io.Serializable;

/**
 * 主键类型转换工具
 */
public final class IdUtils {

    private IdUtils() {
    }

    /**
     * 将 Serializable 主键安全转换为 Long，无法转换时返回 null
     */
    public static Long asLong(Serializable id) {
        if (id == null) {
            return null;
        }
        if (id instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.valueOf(String.valueOf(id));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
