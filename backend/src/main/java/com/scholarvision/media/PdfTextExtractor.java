package com.scholarvision.media;

import com.scholarvision.exception.BusinessException;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;
import static org.springframework.http.HttpStatus.*;

@Component
public class PdfTextExtractor {
    public String extract(Path path) {
        long start = System.nanoTime();
        try (var doc = Loader.loadPDF(path.toFile())) {
            if (doc.getNumberOfPages() > 20) {
                throw new BusinessException(UNPROCESSABLE_ENTITY, "MATERIAL_TOO_LONG", "论文不能超过 20 页");
            }
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            var text = new StringBuilder();
            for (int page = 1; page <= doc.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                text.append(stripper.getText(doc));
                if (System.nanoTime() - start > Duration.ofSeconds(15).toNanos()) {
                    throw new BusinessException(GATEWAY_TIMEOUT, "ANALYSIS_TIMEOUT", "论文解析超时");
                }
                if (text.length() > 20000) {
                    throw new BusinessException(UNPROCESSABLE_ENTITY, "MATERIAL_TOO_LONG", "论文文字超过 20000 字符");
                }
            }
            String result = text.toString().strip();
            if (result.isEmpty()) {
                throw new BusinessException(UNPROCESSABLE_ENTITY, "PDF_TEXT_EMPTY", "请上传具有可复制文字的 PDF");
            }
            return result;
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new BusinessException(UNPROCESSABLE_ENTITY, "PDF_INVALID", "PDF 损坏、加密或无法解析");
        }
    }
}
