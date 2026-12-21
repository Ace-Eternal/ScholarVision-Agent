package com.scholarvision.controller;

import com.scholarvision.exception.BusinessException;
import com.scholarvision.service.AnalysisTaskService;
import com.scholarvision.service.MaterialService;
import com.scholarvision.service.MaterialService.Kind;
import com.scholarvision.service.ReportService;
import com.scholarvision.service.VideoImportService;
import com.scholarvision.vo.ReportDetailVO;
import java.security.Principal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import static org.springframework.http.HttpStatus.*;

@RestController
public class MaterialController {
    private final MaterialService materials;
    private final ReportService reports;
    private final AnalysisTaskService tasks;
    private final VideoImportService imports;

    public MaterialController(MaterialService materials, ReportService reports, VideoImportService imports,
                              AnalysisTaskService tasks) {
        this.tasks = tasks;
        this.materials = materials;
        this.reports = reports;
        this.imports = imports;
    }

    private Kind kind(String type) {
        return type.equals("videos") ? Kind.VIDEO : Kind.PAPER;
    }

    @GetMapping("/api/{type:videos|papers}")
    public MaterialService.Page list(@PathVariable String type, Principal principal,
                                     @RequestParam(required = false) String limit,
                                     @RequestParam(required = false) String before,
                                     @RequestParam(required = false) String q) {
        return materials.list(kind(type), Long.parseLong(principal.getName()), limit, before, q);
    }

    @PostMapping(value = "/api/{type:videos|papers}", consumes = "multipart/form-data")
    @ResponseStatus(CREATED)
    public MaterialService.Card upload(@PathVariable String type, Principal principal, MultipartHttpServletRequest request) {
        var files = request.getFiles("file");
        if (files.size() != 1 || request.getMultiFileMap().size() != 1) {
            throw new BusinessException(BAD_REQUEST, "FILE_MISSING", "一次只能上传一份资料");
        }
        return materials.upload(kind(type), files.getFirst(), Long.parseLong(principal.getName()));
    }

    public record VideoLink(String url) {}

    @PostMapping(value = "/api/videos/import", consumes = "application/json")
    @ResponseStatus(CREATED)
    public MaterialService.Card importVideo(@RequestBody VideoLink link, Principal principal) {
        return imports.importVideo(Long.parseLong(principal.getName()), link.url());
    }

    public record Analysis(String videoId, String paperId, String question) {}

    @PostMapping(value = "/api/reports/from-materials", consumes = "application/json")
    @ResponseStatus(CREATED)
    public ReportDetailVO analyze(@RequestBody Analysis analysis, Principal principal) {
        return reports.fromMaterials(id(analysis.videoId()), id(analysis.paperId()), analysis.question(),
                Long.parseLong(principal.getName()));
    }

    @PostMapping(value = "/api/analysis-tasks", consumes = "application/json")
    @ResponseStatus(ACCEPTED)
    public AnalysisTaskService.Receipt submit(@RequestBody Analysis analysis, Principal principal) {
        return tasks.submit(Long.parseLong(principal.getName()), id(analysis.videoId()), id(analysis.paperId()),
                analysis.question());
    }

    @GetMapping("/api/analysis-tasks/{taskId}")
    public AnalysisTaskService.State task(@PathVariable String taskId, Principal principal) {
        return tasks.get(Long.parseLong(principal.getName()), id(taskId));
    }

    private long id(String raw) {
        if (raw != null && raw.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(raw);
            } catch (NumberFormatException ignored) {
                // 超出 BIGINT 上限统一作为参数错误。
            }
        }
        throw new BusinessException(BAD_REQUEST, "INVALID_ID", "资料编号必须为正整数");
    }
}
