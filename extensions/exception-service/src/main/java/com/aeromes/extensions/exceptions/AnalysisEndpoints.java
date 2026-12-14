package com.aeromes.extensions.exceptions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class AnalysisEndpoints {
    final AnalysisService service;
    public AnalysisEndpoints(AnalysisService service){this.service=service;}
    Actor actor(HttpServletRequest r){return (Actor)r.getAttribute("actor");}
    Object ok(Object value){return Map.of("code",0,"data",value);}
    @PostMapping("/ext/terminal/commands/{id}/analyses")public Object create(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid AnalysisService.Request input){return ok(service.create(actor(r),id,input));}
    @GetMapping("/ext/analyses/{id}")public Object get(HttpServletRequest r,@PathVariable UUID id){return ok(service.get(actor(r),id));}
    @GetMapping("/ext/analyses/{id}/context")public Object context(HttpServletRequest r,@PathVariable UUID id){return ok(service.context(actor(r),id));}
    @PostMapping("/ext/analyses/{id}/adopt")public Object adopt(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid AnalysisService.Adoption input){return ok(service.adopt(actor(r),id,input));}
}
