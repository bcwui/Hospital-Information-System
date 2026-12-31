package com.project.his.utils;

import com.project.his.exception.BusinessException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Set;

/**
 * 上传文件安全校验工具：
 * 头像校验扩展名白名单 + Magic Number + 大小限制；PDF 校验文件头 + 大小 + 页数上限。
 */
public final class FileValidateUtils {

    /** 头像最大 2MB */
    public static final long MAX_AVATAR_BYTES = 2 * 1024 * 1024L;
    /** PDF 最大 20MB */
    public static final long MAX_PDF_BYTES = 20 * 1024 * 1024L;
    /** PDF 最大页数 */
    public static final int MAX_PDF_PAGES = 200;

    private static final Set<String> IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");

    private FileValidateUtils() {
    }

    /**
     * 校验头像图片并返回规范化扩展名（jpg / png / webp）
     */
    public static String validateImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("头像文件不能为空");
        }
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new BusinessException("头像文件大小不能超过2MB");
        }
        String extension = extractExtension(file.getOriginalFilename());
        if (!IMAGE_EXTENSIONS.contains(extension)) {
            throw new BusinessException("仅支持 jpg/jpeg/png/webp 格式的图片");
        }
        String actualType = detectImageType(readHeader(file, 12));
        if (actualType == null) {
            throw new BusinessException("文件内容不是合法的图片格式");
        }
        if (!matchesExtension(extension, actualType)) {
            throw new BusinessException("文件扩展名与实际内容不一致");
        }
        return actualType;
    }

    /**
     * 校验 PDF 文件（文件头、大小、页数上限）
     */
    public static void validatePdf(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("PDF文件不能为空");
        }
        if (file.getSize() > MAX_PDF_BYTES) {
            throw new BusinessException("PDF文件大小不能超过20MB");
        }
        String extension = extractExtension(file.getOriginalFilename());
        if (!"pdf".equals(extension)) {
            throw new BusinessException("仅支持 PDF 格式文件");
        }
        byte[] header = readHeader(file, 5);
        if (header.length < 5
                || header[0] != '%' || header[1] != 'P' || header[2] != 'D' || header[3] != 'F' || header[4] != '-') {
            throw new BusinessException("文件内容不是合法的 PDF 格式");
        }
        try (InputStream in = file.getInputStream();
             PDDocument document = Loader.loadPDF(in.readAllBytes())) {
            if (document.getNumberOfPages() > MAX_PDF_PAGES) {
                throw new BusinessException("PDF页数不能超过" + MAX_PDF_PAGES + "页");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("PDF文件解析失败，请检查文件是否损坏");
        }
    }

    /**
     * 清洗文件名：去除路径与控制字符，超长截断，避免路径穿越与非法字符注入
     */
    public static String sanitizeFilename(String filename) {
        if (filename == null) {
            return "file";
        }
        String name = filename.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\r\\n\\t\\u0000]", "").trim();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return "file";
        }
        return name.length() > 100 ? name.substring(name.length() - 100) : name;
    }

    private static String extractExtension(String filename) {
        if (filename == null) {
            return "";
        }
        String sanitized = sanitizeFilename(filename);
        int dot = sanitized.lastIndexOf('.');
        if (dot < 0 || dot == sanitized.length() - 1) {
            return "";
        }
        return sanitized.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static byte[] readHeader(MultipartFile file, int length) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(length);
        } catch (IOException e) {
            throw new BusinessException("读取上传文件失败");
        }
    }

    private static String detectImageType(byte[] header) {
        // JPEG: FF D8 FF
        if (header.length >= 3
                && (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8 && (header[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (header.length >= 8
                && (header[0] & 0xFF) == 0x89 && header[1] == 'P' && header[2] == 'N' && header[3] == 'G'
                && header[4] == 0x0D && header[5] == 0x0A && header[6] == 0x1A && header[7] == 0x0A) {
            return "png";
        }
        // WEBP: RIFF....WEBP
        if (header.length >= 12
                && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P') {
            return "webp";
        }
        return null;
    }

    private static boolean matchesExtension(String extension, String actualType) {
        if ("jpg".equals(actualType)) {
            return "jpg".equals(extension) || "jpeg".equals(extension);
        }
        return actualType.equals(extension);
    }
}
