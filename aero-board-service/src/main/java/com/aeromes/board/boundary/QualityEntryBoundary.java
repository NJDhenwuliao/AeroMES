package com.aeromes.board.boundary;
import com.aeromes.board.control.QualityStatisticsAppService;
import com.aeromes.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequiredArgsConstructor public class QualityEntryBoundary {
    private final QualityStatisticsAppService app;
    private final com.aeromes.api.feign.ProcessFeign process;
    @GetMapping("/quality/{no}/original") public Result<List<Map<String,Object>>> reviewOriginal(@PathVariable String no){return Result.ok(app.originals(no));}
    /** 录入统一归属工序服务，再由统计服务读取原始凭证。 */
    @PostMapping("/quality/inspection")
    @com.aeromes.common.config.RequireRole({"QC","TEAM_LEADER"})
    public Result<Map<String,Object>> enterInspectionResult(@jakarta.validation.Valid @RequestBody com.aeromes.api.dto.InspectionSubmissionDTO cmd){
        return Result.ok(com.aeromes.common.util.Rules.remote(process.inspection(Map.of("inspection",cmd,"actor",com.aeromes.common.context.UserContext.get()))));
    }
}
