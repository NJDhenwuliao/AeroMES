package com.aeromes.extensions.supply;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Algorithm contracts and exhaustive small-pool oracle, not a copy of the greedy algorithm. */
class AllocationComparisonTest {
 final AllocationPlanner planner=new AllocationPlanner();
 static BigDecimal n(String x){return new BigDecimal(x);}
 Map<String,Object> candidate(int id,String stock,String reserved,int days){return new HashMap<>(Map.of("balance_id",new UUID(0,id),"lot_id",new UUID(1,id),"on_hand_qty",n(stock),"reserved_qty",n(reserved),"expires_on",LocalDate.of(2026,12,1).plusDays(days),"inspected_at","2026-11-14T00:00:00Z","lot_version",1L,"balance_version",1L));}
 Map<String,Object> original(int id,String qty,String issued,String released){return Map.of("balance_id",new UUID(0,id),"quantity",n(qty),"issued_qty",n(issued),"released_qty",n(released));}
 @Test void strategiesExpressRealTradeoffsAndExcludeAlreadyIssued(){
  var original=List.of(original(99,"3","2","0"),original(2,"3","0","0"));var candidates=List.of(candidate(2,"3","3",30),candidate(3,"3","0",1),candidate(4,"10","0",60));
  var keep=planner.plan(original,candidates,"KEEP_THEN_FEFO");var fefo=planner.plan(original,candidates,"FEFO_ALL");var few=planner.plan(original,candidates,"MIN_LOTS");
  assertEquals(0,keep.quantity().compareTo(n("4")));assertEquals(0,keep.targets().stream().map(AllocationPlanner.Target::keptQty).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(n("3")));assertEquals(2,keep.targets().size());
  assertEquals(new UUID(1,3),fefo.targets().get(0).lotId());assertEquals(0,fefo.targets().get(0).quantity().compareTo(n("3")));assertEquals(1,few.targets().size());assertEquals(new UUID(1,4),few.targets().get(0).lotId());
 }
 @Test void neverBorrowsAnotherReservationAndShortageIsExplicit(){
  var original=List.of(original(2,"2","0","0"),original(99,"3","0","0"));var candidates=List.of(candidate(2,"3","3",10),candidate(3,"8","7",20));
  for(String strategy:AllocationPlanner.STRATEGIES){var p=planner.plan(original,candidates,strategy);assertEquals("STOCK_SHORTAGE",p.blockCode());assertEquals(0,p.shortage().compareTo(n("2")));assertEquals(0,p.targets().stream().map(AllocationPlanner.Target::quantity).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(n("3")));}
 }
 @Test void decimalRemainderIsExactAndReleasedQtyIsNotCounted(){
  var original=List.of(original(99,"1.0000","0.9998","0.0001"));for(String strategy:AllocationPlanner.STRATEGIES){var p=planner.plan(original,List.of(candidate(1,"0.0001","0",10)),strategy);assertNull(p.blockCode());assertEquals(0,p.quantity().compareTo(n("0.0001")));assertEquals(0,p.targets().get(0).quantity().compareTo(n("0.0001")));}
 }
 @Test void inputOrderDoesNotChangeAnyAllocation(){
  var rows=new ArrayList<>(List.of(candidate(1,"3","0",10),candidate(2,"3","0",10),candidate(3,"9","0",30)));var original=List.of(original(99,"5","0","0"));for(String strategy:AllocationPlanner.STRATEGIES){var expected=planner.plan(original,rows,strategy);for(int i=0;i<15;i++){Collections.shuffle(rows,new Random(i));assertEquals(expected,planner.plan(original,rows,strategy));}}
 }
 @Test void fewestLotsMatchesExhaustiveSubsetOracleForSmallPools(){
  var random=new Random(4701);for(int trial=0;trial<250;trial++){int count=1+random.nextInt(7),need=1+random.nextInt(22);var candidates=new ArrayList<Map<String,Object>>();int[] capacity=new int[count];for(int i=0;i<count;i++){capacity[i]=1+random.nextInt(7);candidates.add(candidate(i+1,""+capacity[i],"0",i));}int optimum=99;for(int mask=1;mask<(1<<count);mask++){int total=0;for(int i=0;i<count;i++)if((mask&(1<<i))!=0)total+=capacity[i];if(total>=need)optimum=Math.min(optimum,Integer.bitCount(mask));}var p=planner.plan(List.of(original(99,""+need,"0","0")),candidates,"MIN_LOTS");if(optimum==99)assertEquals("STOCK_SHORTAGE",p.blockCode());else{assertNull(p.blockCode());assertEquals(optimum,p.targets().size());}}
 }
 @Test void targetLimitNeverLooksLikeAValidPartialPlan(){
  var candidates=new ArrayList<Map<String,Object>>();for(int i=1;i<=51;i++)candidates.add(candidate(i,"1","0",i));for(String strategy:AllocationPlanner.STRATEGIES){var p=planner.plan(List.of(original(99,"51","0","0")),candidates,strategy);assertEquals("ALLOCATION_LIMIT",p.blockCode());}
 }
 @Test void invalidStrategyRejected(){assertThrows(ApiFailure.class,()->planner.plan(List.of(),List.of(),"CHEAPEST_FAKE"));}
}
