package com.project.his.utils;

import com.project.his.exception.BusinessException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class FileValidateUtilsTest {

    private static byte[] pngHeader() {
        return new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
    }

    private static byte[] jpgHeader() {
        return new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0, 0, 0, 0, 0};
    }

    private static byte[] webpHeader() {
        return new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'};
    }

    @Test
    void validateImage_acceptsValidPngJpgWebp() {
        assertEquals("png", FileValidateUtils.validateImage(
                new MockMultipartFile("file", "a.png", "image/png", pngHeader())));
        assertEquals("jpg", FileValidateUtils.validateImage(
                new MockMultipartFile("file", "a.JPEG", "image/jpeg", jpgHeader())));
        assertEquals("webp", FileValidateUtils.validateImage(
                new MockMultipartFile("file", "a.webp", "image/webp", webpHeader())));
    }

    @Test
    void validateImage_rejectsFakeContentTypeAndMismatch() {
        // 伪造 Content-Type 为 image/png，但内容不是图片
        MockMultipartFile fake = new MockMultipartFile("file", "evil.png", "image/png",
                "not an image".getBytes(StandardCharsets.UTF_8));
        BusinessException ex = assertThrows(BusinessException.class, () -> FileValidateUtils.validateImage(fake));
        assertTrue(ex.getMessage().contains("不是合法的图片"));

        // 扩展名与真实内容不一致
        MockMultipartFile mismatch = new MockMultipartFile("file", "a.jpg", "image/jpeg", pngHeader());
        assertThrows(BusinessException.class, () -> FileValidateUtils.validateImage(mismatch));
    }

    @Test
    void validateImage_rejectsDisallowedExtensionEmptyAndOversize() {
        MockMultipartFile gif = new MockMultipartFile("file", "a.gif", "image/gif", pngHeader());
        assertThrows(BusinessException.class, () -> FileValidateUtils.validateImage(gif));

        MockMultipartFile empty = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);
        assertThrows(BusinessException.class, () -> FileValidateUtils.validateImage(empty));

        byte[] oversize = new byte[(int) FileValidateUtils.MAX_AVATAR_BYTES + 1];
        System.arraycopy(pngHeader(), 0, oversize, 0, 12);
        MockMultipartFile big = new MockMultipartFile("file", "big.png", "image/png", oversize);
        BusinessException ex = assertThrows(BusinessException.class, () -> FileValidateUtils.validateImage(big));
        assertTrue(ex.getMessage().contains("2MB"));
    }

    @Test
    void validatePdf_acceptsValidPdf() throws Exception {
        byte[] pdf = createPdf(2);
        assertDoesNotThrow(() -> FileValidateUtils.validatePdf(
                new MockMultipartFile("file", "guide.pdf", "application/pdf", pdf)));
    }

    @Test
    void validatePdf_rejectsFakeHeaderAndWrongExtension() {
        MockMultipartFile fake = new MockMultipartFile("file", "fake.pdf", "application/pdf",
                "hello world".getBytes(StandardCharsets.UTF_8));
        BusinessException ex = assertThrows(BusinessException.class, () -> FileValidateUtils.validatePdf(fake));
        assertTrue(ex.getMessage().contains("不是合法的 PDF"));

        MockMultipartFile wrongExt = new MockMultipartFile("file", "a.txt", "text/plain",
                "%PDF-1.4".getBytes(StandardCharsets.UTF_8));
        assertThrows(BusinessException.class, () -> FileValidateUtils.validatePdf(wrongExt));
    }

    @Test
    void validatePdf_rejectsTooManyPages() throws Exception {
        byte[] pdf = createPdf(FileValidateUtils.MAX_PDF_PAGES + 1);
        BusinessException ex = assertThrows(BusinessException.class, () -> FileValidateUtils.validatePdf(
                new MockMultipartFile("file", "big.pdf", "application/pdf", pdf)));
        assertTrue(ex.getMessage().contains("页数"));
    }

    @Test
    void sanitizeFilename_stripsPathAndControlChars() {
        assertEquals("evil.pdf", FileValidateUtils.sanitizeFilename("../../etc/evil.pdf"));
        assertEquals("a.pdf", FileValidateUtils.sanitizeFilename("C:\\temp\\a.pdf"));
        assertEquals("file", FileValidateUtils.sanitizeFilename(null));
        assertEquals("file", FileValidateUtils.sanitizeFilename(".."));
        assertEquals("a\nb.pdf".replace("\n", ""), FileValidateUtils.sanitizeFilename("a\nb.pdf"));
        assertTrue(FileValidateUtils.sanitizeFilename("x".repeat(200) + ".pdf").length() <= 100);
    }

    private static byte[] createPdf(int pages) throws Exception {
        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                document.addPage(new PDPage());
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }
}
