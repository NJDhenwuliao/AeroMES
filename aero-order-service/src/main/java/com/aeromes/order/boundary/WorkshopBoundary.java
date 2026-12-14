package com.aeromes.order.boundary;
import com.aeromes.common.result.Result; import com.aeromes.order.control.WorkOrderAppService; import lombok.RequiredArgsConstructor; import org.springframework.web.bind.annotation.*; import java.util.*;
@RestController @RequestMapping("/workshop") @RequiredArgsConstructor public class WorkshopBoundary {private final WorkOrderAppService c; @GetMapping("/options") public Result<List<String>>options(){return Result.ok(c.workshops());}}
