package com.aeromes.api.feign;
import com.aeromes.api.dto.*;
import com.aeromes.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@FeignClient(name = "aero-order-service", contextId = "orderFeign", url = "${aero.clients.order-url:}", path = "/internal", configuration = com.aeromes.api.config.InternalFeignConfiguration.class)
public interface OrderFeign {
    @GetMapping("/work-orders") Result<List<WorkOrderView>> workOrders();
    @PostMapping("/operation/progress") Result<Boolean> applyProgress(@RequestBody List<WoOperationView> operations);
    @PostMapping("/adjustment") Result<Boolean> adjustment(@RequestBody OrderAdjustmentDTO request);
    @GetMapping("/work-order/{woNo}") Result<WorkOrderView> getWorkOrder(@PathVariable("woNo") String woNo);
    @GetMapping("/operation") Result<List<WoOperationView>> listOperations(@RequestParam(value = "woNo", required = false) String woNo);
}
