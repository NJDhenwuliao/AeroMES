package com.aeromes.order.boundary;

import com.aeromes.common.result.Result;
import com.aeromes.order.control.WorkOrderAppService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.Map;

/** UML U2：工单审批界面。 */
@RestController
@RequestMapping("/work-order")
@RequiredArgsConstructor
public class WorkOrderApprovalBoundaryController {
    private final WorkOrderAppService workOrderAppService;
    private final com.aeromes.order.control.WorkOrderLifecycleService lifecycle;
    @PostMapping("/{woNo}/{action:hold|resume|close}")
    @com.aeromes.common.config.RequireRole({"SUPERVISOR","TEAM_LEADER"})
    public Result<Void> lifecycle(@PathVariable String woNo,@PathVariable String action,@RequestBody(required=false) Map<String,String> cmd) {lifecycle.change(woNo,action,cmd==null?null:cmd.get("reason"));return Result.ok();}

    /** UML：查看齐套率。 */
    @GetMapping("/{woNo}/kit-rate")
    public Result<BigDecimal> viewKitRate(@PathVariable String woNo) { return Result.ok(workOrderAppService.queryKitRate(woNo)); }

    /** UML：提交审批。 */
    @PostMapping("/{woNo}/submit")
    public Result<Void> submitApproval(@PathVariable String woNo) { workOrderAppService.submitApproval(woNo); return Result.ok(); }

    @PostMapping("/{woNo}/release")
    @com.aeromes.common.config.RequireRole({"SUPERVISOR"})
    public Result<Void> release(@PathVariable String woNo) { workOrderAppService.releaseWorkOrder(woNo); return Result.ok(); }

    @PostMapping("/{woNo}/return")
    @com.aeromes.common.config.RequireRole({"SUPERVISOR"})
    public Result<Void> returnToDraft(@PathVariable String woNo) { workOrderAppService.returnToDraft(woNo); return Result.ok(); }

    @PostMapping("/{woNo}/terminate")
    public Result<Void> terminate(@PathVariable String woNo, @RequestBody Map<String, String> body) {
        workOrderAppService.terminateWorkOrder(woNo, body.get("reason"));
        return Result.ok();
    }
}
