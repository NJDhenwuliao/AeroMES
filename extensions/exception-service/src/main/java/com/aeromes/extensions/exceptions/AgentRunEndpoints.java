package com.aeromes.extensions.exceptions;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.concurrent.*;
@RestController public class AgentRunEndpoints {
 @org.springframework.beans.factory.annotation.Autowired AgentComparisons comparisons;
 final AgentRuns runs;final ScheduledExecutorService streams=Executors.newScheduledThreadPool(2,r->{var t=new Thread(r,"agent-events");t.setDaemon(true);return t;});final Semaphore slots=new Semaphore(8);
 public AgentRunEndpoints(AgentRuns runs){this.runs=runs;}
 Actor actor(HttpServletRequest r){return (Actor)r.getAttribute("actor");}Object ok(Object x){return Map.of("code",0,"data",x);}
 @GetMapping("/ext/agent-runs")Object list(HttpServletRequest r){return ok(runs.list(actor(r)));}
 @PostMapping("/ext/agent-runs")Object create(HttpServletRequest r,@Valid @RequestBody AgentRuns.Create in){return ok(runs.create(actor(r),in));}
 @GetMapping("/ext/agent-runs/{id}")Object get(HttpServletRequest r,@PathVariable UUID id){return ok(runs.get(actor(r),id));}
 record Question(@jakarta.validation.constraints.NotNull UUID requestId,@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=1000)String question){}
 @PostMapping("/ext/agent-runs/{id}/questions")Object question(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody Question in){return ok(runs.question(actor(r),id,in.requestId(),in.question()));}
 @PostMapping("/ext/agent-runs/{id}/resume")Object resume(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody AgentRuns.Transition in){return ok(runs.resume(actor(r),id,in));}
 @PostMapping("/ext/agent-runs/{id}/cancel")Object cancel(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody AgentRuns.Transition in){return ok(runs.cancel(actor(r),id,in));}
 @PostMapping("/ext/agent-runs/{id}/select-plan")Object select(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody AgentComparisons.Selection in){return ok(comparisons.select(actor(r),id,in));}
 @PostMapping("/ext/agent-runs/{id}/confirm")Object confirm(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody AgentRuns.Confirm in){return ok(runs.confirm(actor(r),id,in));}
 @GetMapping(value="/ext/agent-runs/{id}/events",produces="text/event-stream")SseEmitter events(HttpServletRequest r,@PathVariable UUID id,@RequestParam(defaultValue="0")long after){
  var a=actor(r);runs.access(a,runs.row(id,false));ApiFailure.require(after>=0&&slots.tryAcquire(),429,"STREAM_BUSY","事件连接繁忙，请稍后重连");
  var emitter=new SseEmitter(18000L);long[] cursor={after};long deadline=System.currentTimeMillis()+15000;var closed=new java.util.concurrent.atomic.AtomicBoolean();var task=new java.util.concurrent.atomic.AtomicReference<ScheduledFuture<?>>();
  Runnable stop=()->{if(closed.compareAndSet(false,true)){slots.release();var f=task.get();if(f!=null)f.cancel(false);}};
  emitter.onCompletion(stop);emitter.onTimeout(stop);emitter.onError(e->stop.run());
  task.set(streams.scheduleWithFixedDelay(()->{
   if(closed.get())return;
   try{
    var current=runs.row(id,false);runs.access(a,current);for(var e:runs.s.db.query("select * from agent_event where run_id=? and id>? order by id limit 100",runs.s::row,id,cursor[0])){cursor[0]=((Number)e.get("id")).longValue();Object event=runs.s.camel(e);if(runs.knowledge!=null)event=runs.knowledge.protect(a,current.get("warehouse_code").toString(),event);emitter.send(SseEmitter.event().id(""+cursor[0]).name("progress").data(event));}
    emitter.send(SseEmitter.event().comment("heartbeat"));if(System.currentTimeMillis()>deadline){emitter.complete();stop.run();}
   }catch(Exception e){emitter.completeWithError(e);stop.run();}
  },0,2,TimeUnit.SECONDS));if(closed.get())task.get().cancel(false);return emitter;
 }
 @jakarta.annotation.PreDestroy void shutdown(){streams.shutdownNow();}
}
