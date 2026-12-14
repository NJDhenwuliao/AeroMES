package com.aeromes.process.boundary;
import com.aeromes.process.control.*;
import com.aeromes.process.mapper.*;
import com.aeromes.api.dto.*;
import com.aeromes.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequestMapping("/internal") @RequiredArgsConstructor public class ProcessInternalBoundary {
    private final OperationReportAppService app;private final ResourceOccupancyAppService resource;
    private final WoOperationMapper operations;private final ReportRecordMapper reports;private final InspectionRecordMapper inspections;private final EquipmentLedgerMapper equipment;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final jakarta.validation.Validator validator;
    @PostMapping("/inspection") public Result<com.aeromes.process.domain.InspectionRecord> inspection(@RequestBody Map<String,Object> request) {
        com.aeromes.process.dto.InspectionCommand command=json.convertValue(request.get("inspection"),com.aeromes.process.dto.InspectionCommand.class);
        com.aeromes.common.util.Rules.require(command!=null&&validator.validate(command).isEmpty(),"检验数据不完整");
        com.aeromes.common.context.LoginUser actor=json.convertValue(request.get("actor"),com.aeromes.common.context.LoginUser.class);
        com.aeromes.common.util.Rules.require(actor!=null&&actor.getUserId()!=null&&(actor.hasRole("ADMIN")||actor.hasRole("QC")||actor.hasRole("TEAM_LEADER")),"检验需质量或班组权限");
        // 仅 INTERNAL 凭据可访问本边界；业务签认人来自质量服务验证过的登录上下文。
        var internal=com.aeromes.common.context.UserContext.get();
        try {com.aeromes.common.context.UserContext.set(actor);return Result.ok(app.inspect(command));}
        finally {com.aeromes.common.context.UserContext.set(internal);}
    }
    @GetMapping("/operation") public Result<List<? extends WoOperationView>> operations(@RequestParam String woNo) {return Result.ok(app.listOperations(woNo));}
    @PostMapping("/assignment") public Result<Boolean> assignment(@RequestBody AssignmentDTO data) {app.assignment(data);return Result.ok(true);}
    @PostMapping("/schedule") public Result<Boolean> schedule(@RequestBody OrderAdjustmentDTO data) {resource.adjustSchedule(data);return Result.ok(true);}
    @GetMapping("/source") public Result<Map<String,Object>> source() {return Result.ok(Map.of("operations",operations.selectList(null),"reports",reports.selectList(null).stream().filter(r->r.fetchByPeriod(java.time.LocalDate.of(1900,1,1),java.time.LocalDate.now())).toList(),"inspections",inspections.selectList(null).stream().map(com.aeromes.process.domain.InspectionRecord::getOriginal).toList(),"equipment",equipment.selectList(null)));}
}
