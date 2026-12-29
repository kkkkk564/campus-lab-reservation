package com.campus.lab.util;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 密码哈希。
 *
 * <p>新密码统一使用 <b>BCrypt</b>（自带随机盐、可调工作因子）。旧数据里的
 * {@code hex(salt)$hex(sha256(salt+raw))} 仍可校验；用户下次登录成功时会自动重哈希为 BCrypt，
 * 无需强制全员重置密码。</p>
 *
 * <p>校验使用 {@link MessageDigest#isEqual(byte[], byte[])} 做常量时间比较。</p>
 */
public final class PasswordUtil {

    /** 工作因子 10（约 2^10 轮），单次校验几十毫秒——足以拖慢离线爆破，又不至于拖垮登录。 */
    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(10);

    /** 工具类禁止实例化。 */
    private PasswordUtil() {
    }

    /** 生成 BCrypt 哈希（形如 $2a$10$...）。 */
    public static String hash(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("密码不能为空");
        }
        return ENCODER.encode(raw);
    }

    /**
     * 校验密码：BCrypt 直接比对；旧 SHA-256 加盐格式走兼容分支。
     */
    public static boolean verify(String raw, String stored) {
        if (raw == null || stored == null || stored.isBlank()) {
            return false;
        }
        if (isBcrypt(stored)) {
            try {
                return ENCODER.matches(raw, stored);
            } catch (Exception e) {
                return false;
            }
        }
        return verifyLegacy(raw, stored);
    }

    /**
     * 是否需要在本次登录成功后把旧哈希升级为 BCrypt。
     *
     * 由 {@code AuthService.login} 在密码校验通过后调用：此时手里有明文，才能重新哈希。
     * 所以登录流程不能只做 verify，必须保留这一步，否则旧账号永远停在 SHA-256 上。
     */
    public static boolean needsUpgrade(String stored) {
        return stored != null && !isBcrypt(stored);
    }

    /** BCrypt 哈希以 $2a$ / $2b$ / $2y$ 开头（版本号不同但算法一致），以此判断新旧格式。 */
    public static boolean isBcrypt(String stored) {
        return stored.startsWith("$2a$") || stored.startsWith("$2b$") || stored.startsWith("$2y$");
    }

    // ---------------- 旧格式兼容（SHA-256 + 盐） ----------------

    /**
     * 旧格式为 hex(salt)$hex(sha256(salt + raw))，盐与摘要一起以十六进制存在同一列里
     * （盐本来就不是秘密，明文存储是常规做法）。这套格式真正的弱点是 SHA-256 计算太快、
     * 不抗离线爆破，所以新密码改用 BCrypt，旧数据只做兼容校验。
     * 任何解析失败都返回 false 而不是抛异常：历史脏数据不应把登录接口打成 500。
     */
    private static boolean verifyLegacy(String raw, String stored) {
        int idx = stored.indexOf('$');
        // 找不到分隔符（idx=0 表示开头就是 $）说明不是旧格式，直接判失败
        if (idx <= 0) {
            return false;
        }
        try {
            byte[] salt = fromHex(stored.substring(0, idx));
            byte[] expect = fromHex(stored.substring(idx + 1));
            byte[] actual = digest(raw, salt);
            return MessageDigest.isEqual(expect, actual);
        } catch (Exception e) {
            return false;
        }
    }

    /** 计算 SHA-256(salt || raw)，与旧实现保持相同的拼接顺序，否则老用户的密码将无法校验。 */
    private static byte[] digest(String raw, byte[] salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            return md.digest(raw.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("摘要计算失败", e);
        }
    }

    /** 十六进制转字节；奇数长度或非法字符会抛异常，由调用方按「校验失败」处理。 */
    private static byte[] fromHex(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
