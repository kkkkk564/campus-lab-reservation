package com.campus.lab.service;

import com.campus.lab.common.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 预约附件（导师同意书）的本地文件存储。
 *
 * 设计要点：
 * <ul>
 *   <li>磁盘名 = {@code u<ownerId>_<32位UUID>.<ext>}：既避免中文文件名在不同文件系统上的
 *       编码问题、天然阻断路径穿越，又把「文件属于谁」写进了 key，
 *       预约提交时校验前缀即可阻止把别人的文件挂到自己的预约上；</li>
 *   <li>{@link #load(String)} 用正则校验 key 形态，即使数据库被写脏也读不到目录外的文件；</li>
 *   <li>只接受图片 / Word / PDF，单文件 10MB 上限；</li>
 *   <li>{@link #cleanupOrphans(Collection, long)} 负责回收未被任何预约引用且超过保留期的文件。</li>
 * </ul>
 *
 * 存储根目录由 {@code app.upload-dir} 指定，默认 {@code ./data/uploads}（相对后端启动目录），
 * 可用环境变量 {@code UPLOAD_DIR} 覆盖；启动时取绝对路径并 {@code normalize()}，
 * 之后所有写读都以它为基准，外部传入的只有「文件名」不带目录。
 */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);

    private static final Set<String> ALLOWED_EXT = Set.of(
            "jpg", "jpeg", "png", "gif", "bmp", "webp", "doc", "docx", "pdf");

    /** 单文件上限 10MB，与 application.yml 的 multipart.max-file-size 一致（超限在容器层先被拦）。 */
    private static final long MAX_SIZE = 10L * 1024 * 1024;

    /**
     * 存储 key 形态：可选的 {@code u<ownerId>_} 前缀 + 32 位 hex + 扩展名。
     * 兼容升级前的旧 key（没有前缀），保证历史预约的附件仍能下载。
     */
    private static final Pattern KEY_PATTERN =
            Pattern.compile("(?:u\\d+_)?[a-f0-9]{32}\\.[a-z0-9]{2,5}");

    private final Path root;

    public FileStorageService(@Value("${app.upload-dir:./data/uploads}") String uploadDir) {
        this.root = Path.of(uploadDir).toAbsolutePath().normalize();
    }

    /**
     * 保存上传文件，返回存储 key 与清洗后的原始文件名。
     *
     * 校验链：非空 → 扩展名白名单 → 大小上限 → 文件头与扩展名是否一致 → 落盘。
     * 前三步拦的是「明显不对」，第四步拦的是「把 .exe 改名成 .png」，缺了它就等于没有类型校验。
     *
     * @param ownerId 上传者 id，会写进 key 前缀，用于归属校验
     */
    public StoredFile save(MultipartFile file, Long ownerId) {
        if (file == null || file.isEmpty()) {
            throw new BizException("请选择要上传的文件");
        }
        if (ownerId == null) {
            throw new BizException("上传失败：无法识别当前用户");
        }
        String originalName = sanitizeName(file.getOriginalFilename());
        String ext = extensionOf(originalName);
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BizException("附件仅支持图片（jpg/png/gif/webp/bmp）、Word（doc/docx）和 PDF");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new BizException("附件大小不能超过 10MB");
        }
        // 扩展名可以随便改，必须再看文件头（magic bytes）确认真实类型
        if (!matchesSignature(ext, readHead(file))) {
            throw new BizException("文件内容与扩展名不符，请上传真实的图片 / Word / PDF");
        }
        // 磁盘名与用户上传的原始文件名彻底解耦：规避中文编码 / 重名 / 路径分隔符，且天然可被正则校验
        String key = "u" + ownerId + "_" + UUID.randomUUID().toString().replace("-", "") + "." + ext;
        try {
            Files.createDirectories(root);
            file.transferTo(root.resolve(key));
        } catch (IOException e) {
            log.error("保存附件失败：{}", originalName, e);
            throw new BizException("附件保存失败，请稍后重试");
        }
        return new StoredFile(key, originalName, file.getSize());
    }

    /**
     * 预约提交时校验：key 形态合法、文件存在，且确实由当前用户上传。
     *
     * 归属判断靠前缀解析而非查库：key 形如 {@code u<ownerId>_<uuid>.<ext>}，
     * 直接比对 {@code "u" + ownerId + "_"} 前缀即可。因为分隔符跟着 ownerId 一起拼，
     * userId=1 的账号无法引用 {@code u12_...}（前缀 "u1_" 对不上），
     * 不存在「1 是 12 的前缀」这类误判。
     * 同时要求磁盘上真有这个文件，避免数据库里存着一个早被清理任务的 key。
     */
    public boolean ownedBy(String key, Long ownerId) {
        if (key == null || ownerId == null || !KEY_PATTERN.matcher(key).matches()) {
            return false;
        }
        return key.startsWith("u" + ownerId + "_") && Files.isRegularFile(root.resolve(key));
    }

    /**
     * 仅校验 key 形态与文件存在（下载时使用，兼容历史无前缀 key）。
     *
     * 为什么不校验归属：归属已在预约创建时把关，下载权限由 ReservationService 按
     * 「本人或管理员」判断；这里再把 key 收紧成必须带前缀，反而会让升级前的老附件读不出来。
     * {@link #load(String)} 也复用本方法，所以 key 不合法时连 root 都碰不到。
     */
    public boolean exists(String key) {
        if (key == null || !KEY_PATTERN.matcher(key).matches()) {
            return false;
        }
        return Files.isRegularFile(root.resolve(key));
    }

    /**
     * 读取附件为 Spring {@code Resource}，由控制器以流写出（浏览器下载）。
     *
     * 抛 {@code BizException}（HTTP 400）而不是 404 或 IOException：
     * 前端统一按业务错误提示「附件不存在或已被清理」，也不会把服务器绝对路径带回给调用方。
     */
    public Resource load(String key) {
        if (!exists(key)) {
            throw new BizException("附件不存在或已被清理");
        }
        // exists() 已用正则把 key 限定为 [a-z0-9._]，不含 / 与 ..，因此 resolve 不会跳出 root
        return new FileSystemResource(root.resolve(key));
    }

    /**
     * 清理孤儿附件：未被任何预约引用、且最后修改时间早于保留期的文件。
     *
     * 只扫 {@code root} 这一层，不递归：本服务从不写子目录，递归只会放大误删范围。
     * 用「最后修改时间」而不是创建时间：创建时间在部分文件系统/JDK 上取不到，跨平台行为不一致。
     *
     * @param referencedKeys 数据库中被预约引用的 key 集合
     * @param maxAgeMillis   保留期（例如 24 小时），避免误删刚上传、预约还没提交的文件
     * @return 实际删除的文件数
     */
    public int cleanupOrphans(Collection<String> referencedKeys, long maxAgeMillis) {
        if (!Files.isDirectory(root)) {
            return 0;
        }
        long cutoff = System.currentTimeMillis() - maxAgeMillis;
        int removed = 0;
        try (Stream<Path> files = Files.list(root)) {
            for (Path path : files.toList()) {
                if (!Files.isRegularFile(path)) {
                    continue;
                }
                String name = path.getFileName().toString();
                if (referencedKeys.contains(name)) {
                    continue;
                }
                // 不在引用集合里就当作孤儿：这里刻意不再校验 KEY_PATTERN，
                // 否则手工塞进目录的垃圾文件永远清不掉（它们本就不该存在）
                if (Files.getLastModifiedTime(path).toMillis() > cutoff) {
                    continue;
                }
                if (Files.deleteIfExists(path)) {
                    removed++;
                    log.info("清理孤儿附件：{}", name);
                }
            }
        } catch (IOException e) {
            log.warn("清理孤儿附件失败", e);
        }
        return removed;
    }

    /** 读取文件头（最多 1KB），用于类型嗅探。 */
    private byte[] readHead(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(1024);
        } catch (IOException e) {
            throw new BizException("读取附件失败，请重试");
        }
    }

    /**
     * 根据文件头判断扩展名是否与真实内容一致。
     * 只做「是否匹配」的轻量校验，不引入 Tika 之类的重依赖。
     */
    private boolean matchesSignature(String ext, byte[] head) {
        return switch (ext) {
            case "jpg", "jpeg" -> startsWith(head, 0xFF, 0xD8, 0xFF);
            case "png" -> startsWith(head, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);
            case "gif" -> asciiAt(head, 0, "GIF87a") || asciiAt(head, 0, "GIF89a");
            case "bmp" -> asciiAt(head, 0, "BM");
            case "webp" -> asciiAt(head, 0, "RIFF") && asciiAt(head, 8, "WEBP");
            case "pdf" -> containsAscii(head, "%PDF-");
            // docx / xlsx 都是 ZIP：PK\x03\x04
            // 代价是 xlsx / pptx / 普通 zip 改名也能通过——本校验的目标是挡住伪装的可执行文件，
            // 不是精确识别 Office 子类型，没必要为此引入 Tika
            case "docx" -> startsWith(head, 0x50, 0x4B);
            // 旧版 doc 是 OLE 复合文档；少数为 RTF 伪装 .doc
            case "doc" -> startsWith(head, 0xD0, 0xCF, 0x11, 0xE0) || containsAscii(head, "{\\rtf");
            default -> false;
        };
    }

    private static boolean startsWith(byte[] data, int... signature) {
        if (data == null || data.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if ((data[i] & 0xFF) != signature[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean asciiAt(byte[] data, int offset, String text) {
        if (data == null || data.length < offset + text.length()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (data[offset + i] != (byte) text.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsAscii(byte[] data, String text) {
        return data != null && new String(data, java.nio.charset.StandardCharsets.ISO_8859_1).contains(text);
    }

    /** 去掉路径部分与控制字符，避免把 ../ 或浏览器带上的目录写进文件名 */
    private String sanitizeName(String raw) {
        String name = raw == null ? "" : raw;
        name = name.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("\\p{Cntrl}", "").trim();
        if (name.isEmpty()) {
            name = "导师同意书";
        }
        // 截断时保留尾部，扩展名不会丢
        return name.length() > 120 ? name.substring(name.length() - 120) : name;
    }

    private String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 上传结果：key 用于预约提交，name 用于展示与下载 */
    public record StoredFile(String key, String name, long size) {
    }
}
