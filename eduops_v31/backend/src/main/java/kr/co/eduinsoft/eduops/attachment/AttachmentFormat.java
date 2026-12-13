package kr.co.eduinsoft.eduops.attachment;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import org.springframework.http.HttpStatus;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

final class AttachmentFormat {
    static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final Pattern END = Pattern.compile("startxref\\s+(\\d{1,8})\\s+%%EOF\\s*\\z");

    static void validate(String name, String type, byte[] bytes) {
        if (name == null || !name.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} ._()-]{0,149}") ||
                bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid();
        String suffix = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        boolean valid = switch (suffix) {
            case "pdf" -> "application/pdf".equals(type) && pdf(bytes);
            case "png" -> "image/png".equals(type) && image(bytes, "PNG");
            case "jpg", "jpeg" -> "image/jpeg".equals(type) && image(bytes, "JPEG");
            default -> false;
        };
        if (!valid) throw invalid();
    }

    private static boolean pdf(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        if (!text.matches("(?s)%PDF-(1\\.[0-7]|2\\.0)[\\r\\n].*") || text.contains("/Encrypt")
                || !text.contains("endobj") || !text.contains("/Root")) return false;
        var end = END.matcher(text).region(Math.max(0, text.length() - 1024), text.length());
        if (!end.find()) return false;
        int offset = Integer.parseInt(end.group(1));
        if (offset < 8 || offset >= end.start()) return false;
        String xref = text.substring(offset, end.start());
        return (xref.startsWith("xref") && xref.contains("trailer"))
                || (xref.matches("(?s)\\d+\\s+\\d+\\s+obj\\b.*") && xref.contains("/XRef"));
    }

    private static boolean image(byte[] bytes, String format) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try {
                if (!format.equalsIgnoreCase(reader.getFormatName())) return false;
                reader.setInput(input, true, true);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > 16_000_000) return false;
                reader.addIIOReadWarningListener((source, warning) -> { throw invalid(); });
                return reader.read(0) != null;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException invalid) {
            return false;
        }
    }

    static BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_ATTACHMENT",
                "파일명, 크기와 형식을 확인하세요. 5MB 이하의 암호화되지 않은 PDF, JPG, PNG만 등록할 수 있습니다.");
    }
}
