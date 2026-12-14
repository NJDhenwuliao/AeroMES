package com.aeromes.process.boundary;
import com.aeromes.process.control.*;
import com.aeromes.process.domain.*;
import com.aeromes.process.mapper.*;
import com.aeromes.common.result.*;
import com.aeromes.common.config.RequireRole;
import com.aeromes.common.context.UserContext;
import static com.aeromes.common.util.Rules.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.time.*;
@RestController @RequiredArgsConstructor @RequireRole({"TEAM_LEADER","SUPERVISOR"}) public class OccupancyEntryBoundary {
    private final ResourceOccupancyAppService app; private final EquipmentLedgerMapper equipment; private final ToolingLedgerMapper tools;
    private final ResourceOccupancyMapper occupancy;private final OccupancyPlanMapper plans;private final ProductionScheduleMapper schedules;private final JdbcTemplate jdbc;
    @GetMapping({"/equipment/options","/equipment"}) public Result<List<EquipmentLedger>> selectEquipment() { QueryWrapper<EquipmentLedger> q=new QueryWrapper<>();String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);return Result.ok(equipment.selectList(q.orderByAsc("equipment_code"))); }
    @GetMapping("/tooling/options") public Result<List<ToolingLedger>> tools() { return Result.ok(tools.selectList(null)); }
    @GetMapping("/occupancy/check-conflict") public Result<Map<String,Object>> selectSlot(@RequestParam(required=false) String resourceType,@RequestParam String resourceCode,@RequestParam @DateTimeFormat(pattern="yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,@RequestParam @DateTimeFormat(pattern="yyyy-MM-dd HH:mm:ss") LocalDateTime endTime) {
        List<ResourceOccupancy> hit=app.checkTimeConflict(resourceType,resourceCode,startTime,endTime);Map<String,Object> result=new LinkedHashMap<>();result.put("conflict",!hit.isEmpty());
        if(!hit.isEmpty()){ResourceOccupancy r=hit.get(0);result.put("occupancyNo",r.getOccupancyNo());result.put("startTime",r.getStartTime());result.put("endTime",r.getEndTime());}return Result.ok(result);
    }
    @PostMapping("/occupancy") public Result<ResourceOccupancy> submitOccupancy(@RequestBody ResourceOccupancy row) { ResourceOccupancy cmd=new ResourceOccupancy();cmd.setResourceType(row.getResourceType());cmd.setResourceCode(row.getResourceCode());cmd.setWoNo(row.getWoNo());cmd.setOpSeq(row.getOpSeq());cmd.setStartTime(row.getStartTime());cmd.setEndTime(row.getEndTime());cmd.setOccupyType(row.getOccupyType());return Result.ok(app.registerOccupancy(cmd)); }
    @PostMapping("/occupancy/{no}/release") public Result<Void> releaseOccupancy(@PathVariable String no) {app.releaseOccupancy(no);return Result.ok();}
    @PostMapping("/occupancy/{no}/activate") public Result<Void> activate(@PathVariable String no){app.activateOccupancy(no);return Result.ok();}
    @GetMapping("/occupancy/{no}/plan") public Result<List<OccupancyPlan>> plan(@PathVariable String no) {return Result.ok(plans.selectList(new QueryWrapper<OccupancyPlan>().eq("occupancy_no",no)));}
    @GetMapping("/occupancy/page") public Result<PageResult<ResourceOccupancy>> page(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size,@RequestParam(required=false) String resourceType,@RequestParam(required=false) String status) {
        QueryWrapper<ResourceOccupancy> q=new QueryWrapper<>();if(resourceType!=null&&!resourceType.isBlank())q.eq("resource_type",resourceType);if(status!=null&&!status.isBlank())q.eq("status",status);
        String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.inSql("wo_no","select wo_no from wo_operation where workshop='"+scope.replace("'","''")+"'");
        return Result.ok(PageResult.of(occupancy.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("id"))));
    }
    @GetMapping("/equipment/page") public Result<PageResult<EquipmentLedger>> equipment(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size) {
        QueryWrapper<EquipmentLedger> q=new QueryWrapper<>();String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);return Result.ok(PageResult.of(equipment.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByAsc("equipment_code"))));
    }
    @GetMapping("/tooling/page") public Result<PageResult<ToolingLedger>> tools(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size) {return Result.ok(PageResult.of(tools.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),new QueryWrapper<ToolingLedger>().orderByAsc("tooling_code"))));}
    @PostMapping("/equipment/{code}/state") @org.springframework.transaction.annotation.Transactional public Result<Void> state(@PathVariable String code,@RequestBody Map<String,String> cmd) {
        app.lockEquipmentCapacity("设备",code);
        String state=cmd.get("availStatus");require(List.of("可用","停用").contains(Objects.toString(state,"")),"设备状态无效");
        EquipmentLedger eq=equipment.selectOne(new QueryWrapper<EquipmentLedger>().eq("equipment_code",code));require(eq!=null,"设备不存在");scope(eq.getWorkshop());
        require(!"占用".equals(eq.getAvailStatus()),"占用中设备不能修改状态");eq.setAvailStatus(state);eq.setRunState("停用".equals(state)?"校准停用":"空闲");equipment.updateById(eq);return Result.ok();
    }
    @GetMapping("/schedule") public Result<List<ProductionSchedule>> schedules() {return Result.ok(schedules.selectList(new QueryWrapper<ProductionSchedule>().orderByDesc("id")));}
    @PostMapping("/schedule/auto") public Result<Void> autoSchedule(@RequestBody com.aeromes.api.dto.OrderAdjustmentDTO cmd) {app.adjustSchedule(cmd);return Result.ok();}
}
