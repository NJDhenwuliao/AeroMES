package com.aeromes.order.boundary;
import com.aeromes.api.dto.*;
import com.aeromes.common.result.Result;
import com.aeromes.order.control.WorkOrderAppService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class OrderInternalBoundary {
    private final WorkOrderAppService workOrderAppService;
    private final com.aeromes.order.control.ExecutionProjectionService execution;
    @GetMapping("/work-orders") public Result<List<WorkOrderView>> all() { return Result.ok(execution.workOrders()); }
    @PostMapping("/operation/progress") public Result<Boolean> progress(@RequestBody List<WoOperationView> rows) { execution.applyProgress(rows); return Result.ok(true); }
    @PostMapping("/adjustment") public Result<Boolean> adjustment(@RequestBody OrderAdjustmentDTO row) { execution.adjustment(row); return Result.ok(true); }
    @GetMapping("/work-order/{woNo}")
    public Result<WorkOrderView> workOrder(@PathVariable String woNo) { return Result.ok(workOrderAppService.workOrderView(woNo)); }
    @GetMapping("/operation")
    public Result<List<WoOperationView>> operations(@RequestParam(required = false) String woNo) { return Result.ok(workOrderAppService.operationViews(woNo)); }
}
