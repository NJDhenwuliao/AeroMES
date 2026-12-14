package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.*;

/** A model may prioritize one evidence-backed next read; it cannot change the sorted risk board. */
final class PortfolioPolicy {
 private PortfolioPolicy(){}
 static Map<String,Set<String>> allowed(JsonNode snapshot){
  var out=new LinkedHashMap<String,Set<String>>();
  int i=0;
  for(var row:snapshot.path("records")){
   var actions=new LinkedHashSet<String>();
   if(row.path("frozenLotId").isTextual())actions.add("TRACE_FROZEN");
   if(positive(row,"poolGapQty")&&row.path("poolOrderCount").asInt()>1)actions.add("CHECK_SHARED_STOCK");
   if(positive(row,"inboundQty"))actions.add("CHECK_INBOUND");
   actions.add("CHECK_SCHEDULE");actions.add("CHECK_REQUIREMENT");
   out.put("R"+(++i),actions);
  }
  return out;
 }
 static boolean positive(JsonNode row,String key){
  try{return new BigDecimal(row.path(key).asText()).signum()>0;}
  catch(NumberFormatException ex){return false;}
 }
 static Map<String,String> fallback(JsonNode snapshot,String protocol){
  var all=allowed(snapshot);var first=all.entrySet().iterator().next();
  return Map.of("focus",first.getKey(),"action",first.getValue().iterator().next(),"mode","rules","protocol",protocol);
 }
 static Map<String,String> accept(JsonNode snapshot,JsonNode reply){
  if(reply==null||!reply.isObject()||reply.size()!=4||!reply.path("focus").isTextual()||!reply.path("action").isTextual())
   return fallback(snapshot,"INVALID_RULE_FALLBACK");
  String mode=reply.path("mode").asText(),protocol=reply.path("protocol").asText(),focus=reply.path("focus").asText(),action=reply.path("action").asText();
  if(mode.equals("rules")&&Set.of("NOT_CONFIGURED","INVALID_RULE_FALLBACK","UNCERTAIN_NO_AUTO_RETRY").contains(protocol))return fallback(snapshot,protocol);
  if(mode.equals("llm")&&protocol.equals("VALID")&&allowed(snapshot).getOrDefault(focus,Set.of()).contains(action))
   return Map.of("focus",focus,"action",action,"mode",mode,"protocol",protocol);
  return fallback(snapshot,"INVALID_RULE_FALLBACK");
 }
}
