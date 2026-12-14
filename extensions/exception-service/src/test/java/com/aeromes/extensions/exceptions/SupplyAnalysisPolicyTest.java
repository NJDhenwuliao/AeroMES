package com.aeromes.extensions.exceptions;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
class SupplyAnalysisPolicyTest {
 final ObjectMapper json=new ObjectMapper();
 JsonNode snapshot(){return json.valueToTree(Map.of("evidence",List.of(Map.of("id","E1","status","ok"),Map.of("id","E2","status","error")),"procedures",List.of(Map.of("id","DEMO-SUPPLY@1.0"))));}
 JsonNode result(){return json.valueToTree(Map.of("promptVersion",SupplyAnalysisService.PROMPT,"snapshotHash","hash","mode","rules","draft","待审核","facts",List.of(Map.of("text","事实","evidence",List.of("E1"))),"hypotheses",List.of(),"actions",List.of(Map.of("code","SOURCE_RECHECK","text","核对源批次","evidence",List.of("E1"))),"unknowns",List.of(Map.of("text","读取失败","evidence",List.of("E2")))));}
 @Test void validResultCanCiteFailureOnlyAsUnknown(){assertDoesNotThrow(()->SupplyAnalysisService.validate(snapshot(),"hash",result()));}
 @Test void hashMismatchAndInventedReferenceAreRejected(){assertThrows(ApiFailure.class,()->SupplyAnalysisService.validate(snapshot(),"different",result()));var r=result();((com.fasterxml.jackson.databind.node.ArrayNode)r.path("facts").get(0).path("evidence")).set(0,json.valueToTree("E99"));assertThrows(ApiFailure.class,()->SupplyAnalysisService.validate(snapshot(),"hash",r));}
 @Test void failedEvidenceCannotProveFact(){var r=result();((com.fasterxml.jackson.databind.node.ArrayNode)r.path("facts").get(0).path("evidence")).set(0,json.valueToTree("E2"));assertThrows(ApiFailure.class,()->SupplyAnalysisService.validate(snapshot(),"hash",r));}
 @Test void businessWriteActionIsRejected(){var r=result();((com.fasterxml.jackson.databind.node.ObjectNode)r.path("actions").get(0)).put("code","UNFREEZE");assertThrows(ApiFailure.class,()->SupplyAnalysisService.validate(snapshot(),"hash",r));}
 @Test void operatorReviewIsDeniedWhileWarehouseAndQCMayWriteNotes(){assertFalse(SupplyAnalysisService.reviewer(new Actor(1,"E",List.of("OPERATOR"),"W","")));assertTrue(SupplyAnalysisService.reviewer(new Actor(1,"E",List.of("WAREHOUSE"),"W","")));assertTrue(SupplyAnalysisService.reviewer(new Actor(1,"E",List.of("QC"),"W","")));}
}
