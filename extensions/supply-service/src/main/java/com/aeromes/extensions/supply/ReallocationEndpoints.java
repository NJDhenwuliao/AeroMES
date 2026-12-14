package com.aeromes.extensions.supply;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
@RestController public class ReallocationEndpoints {
 final ReallocationService service;public ReallocationEndpoints(ReallocationService service){this.service=service;}
 Actor a(HttpServletRequest r){return (Actor)r.getAttribute("actor");}Object ok(Object value){return Map.of("code",0,"data",value);}
 @PostMapping("/supply-api/reservations/{id}/reallocation-proposals")Object create(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody ReallocationService.Preview in){return ok(service.create(a(r),id,in));}
 @PostMapping("/supply-api/reservations/{id}/reallocation-comparisons")Object compare(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody ReallocationService.Preview in){return ok(service.compare(a(r),id,in));}
 @GetMapping("/supply-api/reallocation-comparisons/{id}")Object comparison(HttpServletRequest r,@PathVariable UUID id){return ok(service.comparison(a(r),id));}
 @GetMapping("/supply-api/reservations/{id}/reallocation-proposals")Object history(HttpServletRequest r,@PathVariable UUID id){return ok(service.history(a(r),id));}
 @GetMapping("/supply-api/reallocation-proposals/{id}")Object get(HttpServletRequest r,@PathVariable UUID id){return ok(service.detail(a(r),id));}
 @PostMapping("/supply-api/reallocation-proposals/{id}/apply")Object apply(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody ReallocationService.Apply in){return ok(service.apply(a(r),id,in));}
 @PostMapping("/supply-api/reallocation-proposals/{id}/cancel")Object cancel(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody Inputs.Action in){return ok(service.cancel(a(r),id,in));}
}
