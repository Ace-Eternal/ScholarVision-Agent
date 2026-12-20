package com.scholarvision.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.scholarvision.entity.Report;
import com.scholarvision.mapper.ReportMapper;
import com.scholarvision.vo.ReportListVO;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ReportService {
    private final ReportMapper mapper;

    public ReportService(ReportMapper mapper) {
        this.mapper = mapper;
    }

    public List<ReportListVO> listReports() {
        // 历史列表不加载论文、转写和回答等长文本
        var query = new QueryWrapper<Report>()
                .select("id", "video_name", "paper_name", "question", "analysis_mode", "created_at")
                .orderByDesc("created_at", "id");
        return mapper.selectList(query).stream().map(ReportListVO::from).toList();
    }
}
