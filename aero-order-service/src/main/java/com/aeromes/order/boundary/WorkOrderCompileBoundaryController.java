package com.aeromes.order.boundary;

import com.aeromes.common.result.*;
import com.aeromes.order.control.*;
import com.aeromes.order.domain.*;
import com.aeromes.order.dto.WorkOrderSaveRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** UML U2：工单编制界面。 */
@RestController
@RequestMapping("/work-order")
@RequiredArgsConstructor
public class WorkOrderCompileBoundaryController {
    private final WorkOrderAppService workOrderAppService;
    private final WorkOrderSnapshotService snapshotService;

    @GetMapping("/page")
    public Result<PageResult<WorkOrder>> page(@RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size, @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status, @RequestParam(required = false) String workshop) {
        return Result.ok(workOrderAppService.page(page, size, keyword, status, workshop));
    }

    @GetMapping("/{woNo}")
    public Result<WorkOrder> get(@PathVariable String woNo) { return Result.ok(workOrderAppService.get(woNo)); }

    /** UML：编制草稿。来源订单填写时同时校验拆单数量上限。 */
    @PostMapping
    public Result<WorkOrder> compileDraft(@Valid @RequestBody WorkOrderSaveRequest request) {
        return Result.ok(workOrderAppService.createWorkOrder(request.toEntity()));
    }

    @GetMapping("/sales-order/options")
    public Result<List<SalesOrder>> listSalesOrders() { return Result.ok(workOrderAppService.listSalesOrders()); }

    /** UML：拆解订单。多张工单的数量合计由销售订单行锁保证不超计划量。 */
    @PostMapping("/from-sales-order")
    public Result<WorkOrder> splitOrder(@Valid @RequestBody WorkOrderSaveRequest request) {
        if (!org.springframework.util.StringUtils.hasText(request.getSourceOrderNo())) {
            throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.PARAM_INVALID, "拆单必须指定来源销售订单");
        }
        return Result.ok(workOrderAppService.createWorkOrder(request.toEntity()));
    }

    @GetMapping("/demand-preview")
    public Result<Object> preview(@RequestParam String partNo, @RequestParam int qty) {
        return Result.ok(workOrderAppService.expandMaterialDemand(partNo, qty));
    }

    /** UML：调整投料。重新按编制快照展开，已启动下达的工单禁止修改。 */
    @PostMapping("/{woNo}/expand-demand")
    public Result<Object> adjustFeeding(@PathVariable String woNo) { return Result.ok(workOrderAppService.expandMaterialDemand(woNo)); }

    @GetMapping("/{woNo}/operation")
    public Result<List<WoOperation>> operations(@PathVariable String woNo) { return Result.ok(workOrderAppService.operations(woNo)); }

    @GetMapping("/{woNo}/snapshot")
    public Result<Map<String, Object>> snapshot(@PathVariable String woNo) {
        workOrderAppService.get(woNo);
        return Result.ok(snapshotService.versions(woNo));
    }

    @GetMapping("/workshop/options")
    public Result<List<String>> workshops() { return Result.ok(workOrderAppService.workshops()); }
}
