package com.aeromes.extensions.exceptions;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
@RestController public class SupplyAnalysisEndpoints {
 final SupplyAnalysisService service;
 public SupplyAnalysisEndpoints(SupplyAnalysisService service){this.service=service;}
 Actor actor(HttpServletRequest r){return (Actor)r.getAttribute("actor");}
 Object ok(Object value){return Map.of("code",0,"data",value);}
 @GetMapping("/ext/supply/lots/{id}/analyses")Object history(HttpServletRequest r,@PathVariable UUID id){return ok(service.history(actor(r),id));}
 @PostMapping("/ext/supply/lots/{id}/analyses")Object create(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody SupplyAnalysisService.Request input){return ok(service.create(actor(r),id,input));}
 @GetMapping("/ext/supply-analyses/{id}")Object get(HttpServletRequest r,@PathVariable UUID id){return ok(service.get(actor(r),id));}
 @GetMapping("/ext/supply-analyses/{id}/context")Object context(HttpServletRequest r,@PathVariable UUID id){return ok(service.context(actor(r),id));}
 @PostMapping("/ext/supply-analyses/{id}/adopt")Object adopt(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody SupplyAnalysisService.Adoption input){return ok(service.adopt(actor(r),id,input));}
}
