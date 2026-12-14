package com.aeromes.api.feign;
import com.aeromes.api.dto.*;
import com.aeromes.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@FeignClient(name="aero-process-service",contextId="processFeign",url="${aero.clients.process-url:}",path="/internal",configuration=com.aeromes.api.config.InternalFeignConfiguration.class)
public interface ProcessFeign {
    @PostMapping("/inspection") Result<Map<String,Object>> inspection(@RequestBody Map<String,Object> request);
    @GetMapping("/operation") Result<List<WoOperationView>> operations(@RequestParam("woNo") String woNo);
    @PostMapping("/assignment") Result<Boolean> assignment(@RequestBody AssignmentDTO request);
    @GetMapping("/source") Result<Map<String,Object>> source();
    @PostMapping("/schedule") Result<Boolean> adjustSchedule(@RequestBody OrderAdjustmentDTO request);
}
