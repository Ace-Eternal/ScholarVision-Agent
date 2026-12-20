package com.scholarvision;

import static org.assertj.core.api.Assertions.assertThat;
import com.scholarvision.entity.Report;
import com.scholarvision.vo.ReportListVO;
import org.junit.jupiter.api.Test;

class ReportTest {
    @Test
    void mapsListFields() {
        Report r = new Report();
        r.id = 9L;
        r.question = "是否一致？";
        r.answer = "仅详情可见";
        assertThat(ReportListVO.from(r))
                .isEqualTo(new ReportListVO(9L, null, null, r.question, null, null));
    }
}
