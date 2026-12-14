package com.aeromes.process.boundary;
import com.aeromes.process.control.OperationReportAppService;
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
import java.util.*;
@RestController @RequiredArgsConstructor @RequireRole({"OPERATOR","TEAM_LEADER","SUPERVISOR"})
public class ReportTerminalBoundary {
    private final OperationReportAppService app; private final ReportRecordMapper reports; private final OperationLogMapper logs;
    @GetMapping("/operation") public Result<List<WoOperation>> scanBarcode(@RequestParam String woNo) { return Result.ok(app.listOperations(woNo)); }
    @PostMapping("/report/validate") public Result<Integer> enterCompletedQuantity(@Valid @RequestBody ReportCommand command) { return Result.ok(command.getReportQty()-command.getNgQty()); }
    @PostMapping("/report") public Result<ReportRecord> submitReport(@Valid @RequestBody ReportCommand command) { return Result.ok(app.reportOperation(command)); }
    @PostMapping("/operation/start") public Result<Void> startOperation(@Valid @RequestBody OperationCommand command) { app.startOperation(command);return Result.ok(); }
    @PostMapping("/operation/finish") public Result<Void> completeOperation(@Valid @RequestBody OperationCommand command) { app.completeOperation(command);return Result.ok(); }
    @PostMapping("/operation/hold") public Result<Void> holdOperation(@Valid @RequestBody OperationCommand command) { app.holdOperation(command);return Result.ok(); }
    @PostMapping("/operation/resume") public Result<Void> resume(@Valid @RequestBody OperationCommand command) { app.resumeOperation(command);return Result.ok(); }
    @PostMapping("/operation/transfer") public Result<Void> transfer(@Valid @RequestBody OperationCommand command) { app.transferOperation(command);return Result.ok(); }
    @PostMapping("/report/{no}/revoke") @RequireRole({"TEAM_LEADER","SUPERVISOR"}) public Result<Void> revoke(@PathVariable String no,@RequestBody Map<String,String> data) { app.revoke(no,data.get("reason"));return Result.ok(); }
    @GetMapping("/report/page") public Result<PageResult<ReportRecord>> page(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size,@RequestParam(required=false) String woNo) {
        QueryWrapper<ReportRecord> q=new QueryWrapper<>(); if(woNo!=null&&!woNo.isBlank()) { app.listOperations(woNo);q.eq("wo_no",woNo); }
        String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);
        return Result.ok(PageResult.of(reports.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("id"))));
    }
    @GetMapping("/operation/log") public Result<List<OperationLog>> log(@RequestParam String woNo,@RequestParam Integer opSeq) { app.listOperations(woNo);return Result.ok(logs.selectList(new QueryWrapper<OperationLog>().eq("wo_no",woNo).eq("op_seq",opSeq).orderByDesc("id"))); }
}
