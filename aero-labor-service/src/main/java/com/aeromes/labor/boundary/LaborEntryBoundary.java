package com.aeromes.labor.boundary;
import com.aeromes.labor.control.*;
import com.aeromes.labor.domain.*;
import com.aeromes.labor.mapper.*;
import com.aeromes.labor.dto.*;
import com.aeromes.common.result.*;
import com.aeromes.common.config.RequireRole;
import com.aeromes.common.context.UserContext;
import static com.aeromes.common.util.Rules.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import java.util.*;
import java.time.*;
@RestController @RequiredArgsConstructor @RequireRole({"OPERATOR","TEAM_LEADER","SUPERVISOR"}) public class LaborEntryBoundary {
    private final AssignmentAppService assignment;private final LaborSettlementAppService app;private final AssignmentMapper assignments;
    private final LaborRecordMapper records;private final PunchRecordMapper punches;private final CostCollectionMapper costs;
    private final WorkerMaintenanceService workerMaintenance;
    @PostMapping("/worker") @RequireRole({"TEAM_LEADER","SUPERVISOR"}) public Result<Worker> saveWorker(@Valid @RequestBody WorkerCommand cmd){return Result.ok(workerMaintenance.save(cmd));}
    @PostMapping("/record/{no}/settle") @RequireRole({"SUPERVISOR"}) public Result<Void> settle(@PathVariable String no){app.settleLabor(no);return Result.ok();}
    @PostMapping("/record/{no}/void") @RequireRole({"TEAM_LEADER","SUPERVISOR"}) public Result<Void> voidManual(@PathVariable String no,@RequestBody Map<String,String> cmd){app.voidManualLabor(no,cmd.get("reason"));return Result.ok();}
    @PostMapping("/record/{no}/resubmit") public Result<Void> resubmit(@PathVariable String no,@RequestBody Map<String,String> cmd){app.resubmitReportLabor(no,cmd.get("note"));return Result.ok();}
    @GetMapping({"/worker/page","/worker/load","/worker/available"}) public Result<PageResult<Worker>> worker(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size,@RequestParam(required=false) LocalDate date) {List<Worker> all=assignment.workerLoad(date==null?LocalDate.now():date);int from=(int)Math.min(all.size(),Math.max(0,page-1)*Math.min(200,Math.max(1,size)));int end=(int)Math.min(all.size(),from+Math.min(200,Math.max(1,size)));return Result.ok(PageResult.of(all.subList(from,end),all.size(),page,size));}
    @PostMapping("/assignment") @RequireRole({"TEAM_LEADER","SUPERVISOR"}) public Result<Assignment> assignWorker(@Valid @RequestBody AssignmentCommand cmd) {return Result.ok(assignment.assignWorker(cmd));}
    @PostMapping("/assignment/{id}/cancel") @RequireRole({"TEAM_LEADER","SUPERVISOR"}) public Result<Void> cancel(@PathVariable Long id){assignment.cancelAssignment(id);return Result.ok();}
    @PostMapping("/record") public Result<LaborRecord> fillAbnormal(@Valid @RequestBody LaborCommand cmd) {return Result.ok(app.registerLabor(cmd));}
    @PostMapping("/punch/in") public Result<LaborRecord> clockIn(@Valid @RequestBody LaborCommand cmd){return Result.ok(app.clockIn(cmd));}
    @PostMapping("/punch/out/{no}") public Result<LaborRecord> clockOut(@PathVariable String no){return Result.ok(app.clockOut(no));}
    @PostMapping("/punch") public Result<LaborRecord> punch(@RequestBody Map<String,String> cmd){require("完工".equals(cmd.get("punchType")),"开工请使用/punch/in并关联工单");return clockOut(cmd.get("laborNo"));}
    @PostMapping("/record/{no}/audit") @RequireRole({"TEAM_LEADER","SUPERVISOR"}) public Result<Void> audit(@PathVariable String no,@RequestBody Map<String,Object> cmd){app.approveLabor(no,Boolean.TRUE.equals(cmd.get("pass")),Objects.toString(cmd.get("rejectReason"),""));return Result.ok();}
    @PostMapping("/record/batch-audit") @RequireRole({"TEAM_LEADER","SUPERVISOR"}) public Result<Void> batchAudit(@RequestBody List<String> numbers){require(numbers.size()<=100,"单次最多审核100条");for(String no:numbers)app.approveLabor(no,true,null);return Result.ok();}
    @GetMapping("/assignment/page") public Result<PageResult<Assignment>> assignments(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size,@RequestParam(required=false) String woNo){QueryWrapper<Assignment> q=new QueryWrapper<>();if(woNo!=null&&!woNo.isBlank())q.eq("wo_no",woNo);String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);return Result.ok(PageResult.of(assignments.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("id"))));}
    @GetMapping("/record/page") public Result<PageResult<LaborRecord>> records(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size,@RequestParam(required=false) String woNo,@RequestParam(required=false) String status){QueryWrapper<LaborRecord> q=new QueryWrapper<>();if(woNo!=null&&!woNo.isBlank())q.eq("wo_no",woNo);if(status!=null&&!status.isBlank())q.eq("status",status);String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);if(UserContext.hasRole("OPERATOR"))q.eq("emp_no",UserContext.getEmpNo());return Result.ok(PageResult.of(records.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("id"))));}
    @GetMapping("/punch") public Result<List<PunchRecord>> punches(@RequestParam String laborNo){LaborRecord row=records.selectOne(new QueryWrapper<LaborRecord>().eq("labor_no",laborNo));require(row!=null,"工时不存在");scope(row.getWorkshop());return Result.ok(punches.selectList(new QueryWrapper<PunchRecord>().eq("labor_no",laborNo).orderByAsc("punch_time")));}
    @GetMapping("/cost") public Result<List<CostCollection>> cost(@RequestParam(required=false) String woNo){QueryWrapper<CostCollection> q=new QueryWrapper<>();if(woNo!=null&&!woNo.isBlank())q.eq("wo_no",woNo);String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.inSql("wo_no","select wo_no from labor_record where workshop='"+scope.replace("'","''")+"'");return Result.ok(costs.selectList(q.orderByDesc("collect_month")));}
}
