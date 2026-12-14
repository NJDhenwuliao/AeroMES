package com.aeromes.extensions.exceptions;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class PortfolioEndpoints {
 private final PortfolioRuns runs;
 public PortfolioEndpoints(PortfolioRuns runs){this.runs=runs;}
 private Actor actor(HttpServletRequest r){return (Actor)r.getAttribute("actor");}
 private Object ok(Object value){return Map.of("code",0,"data",value);}
 @GetMapping("/ext/supply-portfolio") Object board(HttpServletRequest r,@RequestParam(required=false) String warehouse,
     @RequestParam(required=false) String woNo){return ok(runs.board(actor(r),warehouse,woNo));}
 @PostMapping("/ext/portfolio-runs") Object start(HttpServletRequest r,@Valid @RequestBody PortfolioRuns.Start input){return ok(runs.start(actor(r),input));}
 @GetMapping("/ext/portfolio-runs") Object history(HttpServletRequest r){return ok(runs.history(actor(r)));}
 @GetMapping("/ext/portfolio-runs/{id}") Object get(HttpServletRequest r,@PathVariable UUID id){return ok(runs.get(actor(r),id));}
 @GetMapping("/portfolio-runtime/{id}") Object context(@PathVariable UUID id,@RequestHeader(value="Authorization",required=false) String cap){return ok(runs.context(id,cap));}
}
