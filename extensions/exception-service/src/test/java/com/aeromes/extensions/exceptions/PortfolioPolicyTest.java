package com.aeromes.extensions.exceptions;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PortfolioPolicyTest {
 private final ObjectMapper json=new ObjectMapper();
 private final String snapshot="""
  {"records":[{"frozenLotId":"known","inboundQty":"0","poolGapQty":"0","poolOrderCount":1},
  {"inboundQty":"2.0000","poolGapQty":"1.0000","poolOrderCount":2}]}
  """;
 @Test void rejectsActionAssociatedWithAnotherRow()throws Exception{
  var result=PortfolioPolicy.accept(json.readTree(snapshot),json.readTree("""
   {"focus":"R1","action":"CHECK_INBOUND","mode":"llm","protocol":"VALID"}
   """));
  assertEquals("TRACE_FROZEN",result.get("action"));
  assertEquals("INVALID_RULE_FALLBACK",result.get("protocol"));
 }
 @Test void acceptsSupportedFocusWithoutAcceptingNewFacts()throws Exception{
  var snap=json.readTree(snapshot);
  assertEquals("llm",PortfolioPolicy.accept(snap,json.readTree("""
   {"focus":"R2","action":"CHECK_SHARED_STOCK","mode":"llm","protocol":"VALID"}
   """)).get("mode"));
  assertEquals("rules",PortfolioPolicy.accept(snap,json.readTree("""
   {"focus":"R2","action":"CHECK_SHARED_STOCK","mode":"llm","protocol":"VALID","quantity":999}
   """)).get("mode"));
 }
}
