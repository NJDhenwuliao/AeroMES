package com.aeromes.extensions.exceptions;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

@RestController public class KnowledgeEndpoints {
 final Knowledge k;public KnowledgeEndpoints(Knowledge k){this.k=k;}
 Actor actor(HttpServletRequest r){return (Actor)r.getAttribute("actor");}Object ok(Object x){return Map.of("code",0,"data",x);}
 @GetMapping("/ext/knowledge")Object list(HttpServletRequest r){return ok(k.list(actor(r)));}
 @PostMapping("/ext/knowledge")Object draft(HttpServletRequest r,@Valid @RequestBody Knowledge.Draft in){return ok(k.draft(actor(r),in));}
 @GetMapping("/ext/knowledge/{id}")Object view(HttpServletRequest r,@PathVariable UUID id){return ok(k.view(actor(r),id));}
 @PostMapping("/ext/knowledge/{id}/index")Object index(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody Knowledge.Action in){return ok(k.index(actor(r),id,in));}
 @PostMapping("/ext/knowledge/{id}/publish")Object publish(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody Knowledge.Action in){return ok(k.publish(actor(r),id,in));}
 @PostMapping("/ext/knowledge/{id}/withdraw")Object withdraw(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody Knowledge.Action in){return ok(k.withdraw(actor(r),id,in));}
 @PostMapping("/ext/knowledge/{id}/scope")Object scope(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody Knowledge.Scope in){return ok(k.scope(actor(r),id,in));}
 @PostMapping("/ext/knowledge/references")Object references(HttpServletRequest r,@RequestBody JsonNode in){return ok(k.validate(actor(r),null,in.path("ids")));}
 @PostMapping("/ext/knowledge/retrieval-check")Object check(HttpServletRequest r,@RequestBody JsonNode in){var a=actor(r);k.manager(a);return ok(k.search(a,null,in));}
 String cap(HttpServletRequest r){String h=Objects.toString(r.getHeader("Authorization"),"");require(h.startsWith("Index ")&&h.length()<100,401,"INDEX_AUTH","索引授权缺失");return h.substring(6);}
 @GetMapping("/knowledge-runtime/{id}")Object context(HttpServletRequest r,@PathVariable UUID id,@RequestHeader("X-Index-Lease")UUID lease){return ok(k.indexContext(id,lease,cap(r)));}
 @PostMapping("/knowledge-runtime/{id}")Object complete(HttpServletRequest r,@PathVariable UUID id,@RequestHeader("X-Index-Lease")UUID lease,@RequestBody JsonNode in){return ok(k.completeIndex(id,lease,cap(r),in));}
}
