package com.aeromes.api.feign;
import com.aeromes.api.dto.*;
import com.aeromes.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@FeignClient(name="aero-labor-service",contextId="laborFeign",url="${aero.clients.labor-url:}",path="/internal",configuration=com.aeromes.api.config.InternalFeignConfiguration.class)
public interface LaborFeign {
    @PostMapping("/report-labor") Result<Boolean> reportLabor(@RequestBody LaborReportDTO request);
    @GetMapping("/assigned") Result<Boolean> assigned(@RequestParam("woNo") String woNo,@RequestParam("opSeq") Integer opSeq,@RequestParam("empNo") String empNo);
    @GetMapping("/source") Result<Map<String,Object>> source();
}
