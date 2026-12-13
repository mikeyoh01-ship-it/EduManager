package kr.co.eduinsoft.eduops.attachment;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttachmentFormatTest {
    @Test
    void checksJpegFormatMimeAndName() throws Exception {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(3, 3, BufferedImage.TYPE_INT_RGB), "jpg", output);
        byte[] jpeg = output.toByteArray();
        AttachmentFormat.validate("보고서 (1).JPG", "image/jpeg", jpeg);
        reject("파일.png", "image/png", jpeg);
        reject("증빙.jpg", "image/png", jpeg);
        reject("../sample.jpg", "image/jpeg", jpeg);
        reject("empty.jpg", "image/jpeg", new byte[0]);
        reject("large.jpg", "image/jpeg", new byte[AttachmentFormat.MAX_BYTES + 1]);
    }

    @Test
    void checksPdfCrossReferenceAndTrailer() {
        StringBuilder body = new StringBuilder("%PDF-1.7\n");
        StringBuilder xref = new StringBuilder("xref\n0 4\n0000000000 65535 f \n");
        for (String object : new String[] {
                "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n",
                "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n",
                "3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 100 100] >> endobj\n"}) {
            xref.append(String.format(Locale.ROOT, "%010d 00000 n \n", body.length()));
            body.append(object);
        }
        String pdf = body.toString() + xref + "trailer\n<< /Root 1 0 R /Size 4 >>\nstartxref\n" + body.length() + "\n%%EOF\n";
        AttachmentFormat.validate("교육.pdf", "application/pdf", pdf.getBytes(StandardCharsets.US_ASCII));
        for (String invalid : new String[]{pdf.replace("%%EOF", ""), pdf.replace("xref\n0", "junk\n0"),
                pdf.replace("/Size", "/Encrypt"), pdf + "extra"}) {
            reject("교육.pdf", "application/pdf", invalid.getBytes(StandardCharsets.US_ASCII));
        }
    }

    private static void reject(String name, String type, byte[] data) {
        assertThatThrownBy(() -> AttachmentFormat.validate(name, type, data)).isInstanceOf(BusinessException.class);
    }
}
