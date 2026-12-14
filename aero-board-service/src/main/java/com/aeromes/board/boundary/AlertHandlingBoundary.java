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
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
@RestController @RequiredArgsConstructor public class AlertHandlingBoundary {
    private final DelayAlertAppService app;private final DelayAlertMapper alerts;private final ExpediteMeasureMapper measures;private final JdbcTemplate jdbc;
    @GetMapping("/alert/page") public Result<PageResult<DelayAlert>> page(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size,@RequestParam(required=false) String alertLevel,@RequestParam(required=false) String status){QueryWrapper<DelayAlert> q=new QueryWrapper<>();if(alertLevel!=null&&!alertLevel.isBlank())q.eq("alert_level",alertLevel);if(status!=null&&!status.isBlank())q.eq("status",status);String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);return Result.ok(PageResult.of(alerts.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("scan_time"))));}
    @GetMapping("/alert/{no}") public Result<DelayAlert> viewAlert(@PathVariable String no){DelayAlert row=alerts.selectOne(new QueryWrapper<DelayAlert>().eq("alert_no",no));require(row!=null,"预警不存在");scope(row.getWorkshop());return Result.ok(row);}
    @PostMapping("/alert/{no}/reason") public Result<Void> registerReason(@PathVariable String no,@RequestBody Map<String,String> cmd){DelayAlert row=viewAlert(no).getData();text(cmd.get("reason"),"归因说明");row.setDelayReason(cmd.get("reason"));row.setCauseCategory(cmd.get("causeCategory"));alerts.updateById(row);return Result.ok();}
    @PostMapping("/alert/scan") public Result<Map<String,Object>> scan(@RequestBody(required=false) Map<String,String> cmd){return Result.ok(app.generateAlert(cmd==null?null:cmd.get("workshop")));}
    @PostMapping("/alert/{no}/close") public Result<Void> clear(@PathVariable String no,@RequestBody Map<String,String> cmd){app.clear(no,cmd.get("reason"));return Result.ok();}
    @GetMapping("/expedite/page") public Result<PageResult<ExpediteMeasure>> measures(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size){QueryWrapper<ExpediteMeasure> q=new QueryWrapper<>();String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);return Result.ok(PageResult.of(measures.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("id"))));}
    @PostMapping("/expedite") public Result<ExpediteMeasure> submitPlan(@RequestBody ExpediteMeasure cmd){return Result.ok(app.register(cmd));}
    @PostMapping("/expedite/{no}/approve") @RequireRole({"SUPERVISOR"}) public Result<Void> approve(@PathVariable String no,@RequestBody Map<String,Object> cmd){app.approvePlan(no,Boolean.TRUE.equals(cmd.get("pass")),Objects.toString(cmd.get("rejectReason"),""));return Result.ok();}
    @PostMapping("/expedite/{no}/cancel") @RequireRole({"SUPERVISOR"}) public Result<Void> cancel(@PathVariable String no,@RequestBody Map<String,String> cmd){app.cancel(no,cmd.get("reason"));return Result.ok();}
    @GetMapping("/notifications") public Result<List<Map<String,Object>>> notifications(){
        String scope=UserContext.scopedWorkshop(null);
        String sql="select n.id,n.business_key as \"businessKey\",n.workshop,n.message,n.created_at as \"createdAt\",r.read_at as \"readAt\" from notification n left join notification_read r on r.notification_id=n.id and r.emp_no=?";
        return Result.ok(scope==null?jdbc.queryForList(sql+" order by n.id desc limit 100",UserContext.getEmpNo()):jdbc.queryForList(sql+" where n.workshop=? order by n.id desc limit 100",UserContext.getEmpNo(),scope));
    }
    @PostMapping("/notifications/{id}/read") @RequireRole({"PLANNER","SUPERVISOR","TEAM_LEADER","WAREHOUSE","OPERATOR","QC"}) public Result<Void> readNotification(@PathVariable Long id) {
        List<Map<String,Object>> rows=jdbc.queryForList("select workshop from notification where id=?",id);require(!rows.isEmpty(),"通知不存在");scope((String)rows.get(0).get("workshop"));
        jdbc.update("insert into notification_read(notification_id,emp_no) values(?,?) on conflict do nothing",id,UserContext.getEmpNo());return Result.ok();
    }
}
