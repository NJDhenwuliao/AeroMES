package com.aeromes.process.boundary;
import com.aeromes.process.control.*;
import com.aeromes.process.dto.*;
import com.aeromes.process.domain.*;
import com.aeromes.process.mapper.*;
import com.aeromes.common.result.*;
import com.aeromes.common.config.RequireRole;
import com.aeromes.common.context.UserContext;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
@RestController @RequiredArgsConstructor @RequireRole({"QC","TEAM_LEADER"}) public class InspectionEntryBoundary {
    private final OperationReportAppService app;private final InspectionRecordMapper inspections;
    @PostMapping("/inspection/scrap-approval") @RequireRole({"TEAM_LEADER"}) public Result<Void> approveScrap(@Valid @RequestBody ScrapApprovalCommand cmd) {app.approveScrap(cmd);return Result.ok();}
    @PostMapping("/inspection") public Result<InspectionRecord> enterInspectionResult(@Valid @RequestBody InspectionCommand cmd) { return Result.ok(app.inspect(cmd)); }
    @PostMapping("/inspection/disposition") public Result<InspectionRecord> decideDisposition(@Valid @RequestBody InspectionCommand cmd) { return enterInspectionResult(cmd); }
    @GetMapping("/inspection/page") public Result<PageResult<InspectionRecord>> page(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size,@RequestParam(required=false) String woNo) {
        QueryWrapper<InspectionRecord> q=new QueryWrapper<>();if(woNo!=null&&!woNo.isBlank()) {app.listOperations(woNo);q.eq("wo_no",woNo);}
        String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);
        return Result.ok(PageResult.of(inspections.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("id"))));
    }
}
