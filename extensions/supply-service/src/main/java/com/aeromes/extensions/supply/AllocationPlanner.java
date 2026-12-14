package com.aeromes.extensions.supply;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Component;

/** Pure deterministic allocation: keep the caller's healthy holdings, then FEFO the free stock. */
@Component public class AllocationPlanner {
 static final String RULE="reallocation-v1",STRATEGY="KEEP_THEN_FEFO";
 static final String COMPARISON_RULE="comparison-v1";
 static final List<String> STRATEGIES=List.of(STRATEGY,"FEFO_ALL","MIN_LOTS");
 record Target(UUID lotId,UUID balanceId,BigDecimal quantity,BigDecimal keptQty,long lotVersion,long balanceVersion,String selectionReason){}
 record Plan(BigDecimal quantity,BigDecimal shortage,List<Target> targets,String blockCode){}
 Plan plan(List<Map<String,Object>> original,List<Map<String,Object>> candidates){
  return plan(original,candidates,STRATEGY);
 }
 Plan plan(List<Map<String,Object>> original,List<Map<String,Object>> candidates,String strategy){
  ApiFailure.require(STRATEGIES.contains(strategy),400,"STRATEGY_INVALID","未知换批策略");
  BigDecimal need=original.stream().map(AllocationPlanner::remaining).reduce(BigDecimal.ZERO,BigDecimal::add);
  var own=new HashMap<UUID,BigDecimal>();
  for(var row:original)own.merge((UUID)row.get("balance_id"),remaining(row),BigDecimal::add);
  var ordered=new ArrayList<>(candidates);ordered.sort(Comparator.comparing((Map<String,Object> r)->Objects.toString(r.get("expires_on"),"9999-12-31")).thenComparing(r->r.get("inspected_at").toString()).thenComparing(r->r.get("lot_id").toString()));
  var targets=new LinkedHashMap<UUID,Target>();BigDecimal left=need;
  if(strategy.equals("MIN_LOTS"))ordered.sort(Comparator.<Map<String,Object>,BigDecimal>comparing(row->Store.qty(row,"on_hand_qty").subtract(Store.qty(row,"reserved_qty")).add(own.getOrDefault(row.get("balance_id"),BigDecimal.ZERO))).reversed().thenComparing(row->Objects.toString(row.get("expires_on"),"9999-12-31")).thenComparing(row->row.get("inspected_at").toString()).thenComparing(row->row.get("lot_id").toString()));
  if(strategy.equals(STRATEGY))for(var row:ordered){
   UUID balance=(UUID)row.get("balance_id");BigDecimal kept=own.getOrDefault(balance,BigDecimal.ZERO);
   if(kept.signum()>0){targets.put(balance,target(row,kept,kept));left=left.subtract(kept);}
  }
  for(var row:ordered){
   if(left.signum()==0)break;UUID balance=(UUID)row.get("balance_id");BigDecimal ownQty=own.getOrDefault(balance,BigDecimal.ZERO);BigDecimal free=Store.qty(row,"on_hand_qty").subtract(Store.qty(row,"reserved_qty")).add(strategy.equals(STRATEGY)?BigDecimal.ZERO:ownQty);
   if(free.signum()<=0)continue;
   BigDecimal take=free.min(left);Target previous=targets.get(balance);
   BigDecimal kept=strategy.equals(STRATEGY)?previous==null?BigDecimal.ZERO:previous.keptQty():take.min(ownQty);
   var t=target(row,take.add(previous==null?BigDecimal.ZERO:previous.quantity()),kept);
   if(!strategy.equals(STRATEGY))t=new Target(t.lotId(),t.balanceId(),t.quantity(),t.keptQty(),t.lotVersion(),t.balanceVersion(),strategy.equals("FEFO_ALL")?"全部未发量按FEFO重排，可能调整健康占用":"按可用量降序减少目标批次，可能调整健康占用");
   targets.put(balance,t);left=left.subtract(take);
  }
  String block=targets.size()>50?"ALLOCATION_LIMIT":left.signum()>0?"STOCK_SHORTAGE":null;
  return new Plan(need,left,List.copyOf(targets.values()),block);
 }
 static Target target(Map<String,Object> row,BigDecimal quantity,BigDecimal kept){return new Target((UUID)row.get("lot_id"),(UUID)row.get("balance_id"),quantity,kept,((Number)row.get("lot_version")).longValue(),((Number)row.get("balance_version")).longValue(),kept.signum()>0?"保留原合格占用，新增部分按FEFO":"按有效期和检验时间优先");}
 static BigDecimal remaining(Map<String,Object> row){return Store.qty(row,"quantity").subtract(Store.qty(row,"issued_qty")).subtract(Store.qty(row,"released_qty"));}
}
