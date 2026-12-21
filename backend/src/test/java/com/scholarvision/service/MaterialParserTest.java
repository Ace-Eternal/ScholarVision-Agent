package com.scholarvision.service;

import com.scholarvision.client.AsrClient;
import com.scholarvision.client.ModelCalls;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.*;

class MaterialParserTest {
    private final AudioExtractor audio = mock(AudioExtractor.class);
    private final PdfTextExtractor pdf = mock(PdfTextExtractor.class);
    private final AsrClient asr = mock(AsrClient.class);

    private void parse(MaterialParser parser) {
        parser.parse(Path.of("video.mp4"), Path.of("audio.wav"), Path.of("paper.pdf"),
                new ModelCalls().counters(), new ReportTimings());
    }

    @Test
    void overallDeadlineInterruptsReaderAndKeepsOtherFailure() {
        var exited = new CountDownLatch(1);
        when(audio.extract(any(), any())).thenAnswer(call -> {
            try {
                new CountDownLatch(1).await(10, TimeUnit.SECONDS);
                return 1.0;
            } finally {
                exited.countDown();
            }
        });
        when(pdf.extract(any())).thenThrow(new BusinessException(UNPROCESSABLE_ENTITY, "PDF_INVALID", "PDF 损坏"));
        try (var parser = new MaterialParser(audio, pdf, asr, 5000, 600)) {
            assertThatThrownBy(() -> parse(parser)).isInstanceOf(BusinessException.class)
                    .hasMessageContaining("语音解析超时").hasMessageContaining("PDF 损坏");
            assertThat(exited.getCount()).isZero();
            verifyNoInteractions(asr);
        }
    }

    @Test
    void preservesBothBranchFailures() {
        when(asr.transcribe(any())).thenReturn(" ");
        when(pdf.extract(any())).thenThrow(new BusinessException(UNPROCESSABLE_ENTITY, "PDF_INVALID", "PDF 损坏"));
        try (var parser = new MaterialParser(audio, pdf, asr, 5000, 5000)) {
            assertThatThrownBy(() -> parse(parser)).isInstanceOf(BusinessException.class)
                    .hasMessageContaining("未获得有效转写").hasMessageContaining("PDF 损坏");
        }
    }
}
