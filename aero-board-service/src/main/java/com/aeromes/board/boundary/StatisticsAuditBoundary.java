package com.aeromes.board.boundary;
import com.aeromes.board.control.*;
import com.aeromes.board.domain.*;
import com.aeromes.board.mapper.*;
import com.aeromes.common.result.*;
import com.aeromes.common.config.RequireRole;
import com.aeromes.common.context.UserContext;
import static com.aeromes.common.util.Rules.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequiredArgsConstructor public class StatisticsAuditBoundary {
    private final QualityStatisticsAppService app;private final BoardPushAppService board;private final QualityStatMapper stats;private final DefectSummaryMapper defects;
    @GetMapping("/quality/page") public Result<PageResult<QualityStat>> viewStatistics(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size,@RequestParam(required=false) String statPeriod,@RequestParam(required=false) String workshop){QueryWrapper<QualityStat> q=new QueryWrapper<>();if(statPeriod!=null&&!statPeriod.isBlank())q.eq("stat_period",statPeriod);String scope=UserContext.scopedWorkshop(workshop);if(scope!=null&&!scope.isBlank())q.eq("workshop",scope);return Result.ok(PageResult.of(stats.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("stat_period").orderByAsc("workshop"))));}
    @PostMapping("/quality/calc") @RequireRole({"QC","SUPERVISOR","PLANNER"}) public Result<List<QualityStat>> calc(@RequestBody Map<String,String> cmd){return Result.ok(app.calculatePassRate(cmd.get("statPeriod"),cmd.get("workshop")));}
    @PostMapping("/quality/{no}/audit") @RequireRole({"QC","SUPERVISOR"}) public Result<Void> submitAudit(@PathVariable String no,@RequestBody Map<String,Object> cmd){app.auditData(no,Boolean.TRUE.equals(cmd.get("archive")),Objects.toString(cmd.get("note"),""));return Result.ok();}
    @GetMapping("/quality/{no}/defect") public Result<List<DefectSummary>> defects(@PathVariable String no){QualityStat stat=stats.selectOne(new QueryWrapper<QualityStat>().eq("stat_no",no));require(stat!=null,"统计不存在");scope(stat.getWorkshop());return Result.ok(defects.selectList(new QueryWrapper<DefectSummary>().eq("stat_no",no).orderByDesc("defect_qty")));}
    @GetMapping("/quality/otd") public Result<Map<String,Object>> otd(@RequestParam(required=false) String workshop,@RequestParam(required=false) String period){return Result.ok(board.otd(workshop,period));}
}
