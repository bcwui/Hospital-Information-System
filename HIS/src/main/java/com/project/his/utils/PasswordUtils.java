package com.project.his.utils;

import cn.hutool.crypto.digest.BCrypt;
import com.project.his.common.Constants;
import org.apache.commons.codec.digest.DigestUtils;

/**
 * 密码加密与校验工具。
 * 新密码统一使用 BCrypt（随机盐 + 慢哈希），同时兼容历史 MD5 加盐密码，
 * 历史密码在登录成功后由调用方平滑升级为 BCrypt。
 */
public final class PasswordUtils {

    private PasswordUtils() {
    }

    /**
     * 生成 BCrypt 密码哈希
     */
    public static String encode(String rawPassword) {
        return BCrypt.hashpw(rawPassword, BCrypt.gensalt());
    }

    /**
     * 判断已存储的密码是否为历史 MD5 哈希
     */
    public static boolean isLegacyHash(String storedPassword) {
        return storedPassword != null && !storedPassword.startsWith("$2");
    }

    /**
     * 校验原始密码与已存储哈希是否匹配
     */
    public static boolean matches(String rawPassword, String storedPassword) {
        if (rawPassword == null || storedPassword == null) {
            return false;
        }
        if (isLegacyHash(storedPassword)) {
            return DigestUtils.md5Hex(rawPassword + Constants.SALT).equals(storedPassword);
        }
        return BCrypt.checkpw(rawPassword, storedPassword);
    }
}
