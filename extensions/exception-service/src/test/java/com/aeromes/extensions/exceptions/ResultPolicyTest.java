package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResultPolicyTest {
    @Test void revocationHasDistinctClosureAndCannotCountAsProduction(){
        var c=new java.util.HashMap<String,Object>();c.put("status","ACCEPTED");c.put("progress_state","OBSERVED");c.put("labor_state","CONFIRMED");c.put("receipt",new ObjectMapper().createObjectNode().put("revoked",true));
        assertNull(ExceptionCaseService.resolution(c));c.put("labor_state","REVOKED");assertEquals("REVOCATION_CONFIRMED",ExceptionCaseService.resolution(c));
        c.put("progress_state","WAITING");assertNull(ExceptionCaseService.resolution(c));c.put("status","UNKNOWN");assertNull(ExceptionCaseService.resolution(c));
    }
    @Test void historicalAmbiguitySurvivesLaterFailures(){
        for(int code:List.of(1001,1002,1003,1004,2001,2002,5000,5001))
            for(boolean sent:List.of(true,false))for(boolean network:List.of(true,false)){
                var result=ResultPolicy.failure("UNKNOWN",true,sent,code,network);
                assertEquals("UNKNOWN",result.status());assertTrue(result.uncertain());
            }
    }
    @Test void onlyOutboundTransportFailureCreatesNewAmbiguity(){
        assertEquals(new ResultPolicy.Decision("UNKNOWN",true),ResultPolicy.failure("REGISTERED",false,true,5000,true));
        assertEquals(new ResultPolicy.Decision("REVIEW",false),ResultPolicy.failure("REGISTERED",false,false,5000,true));
        assertEquals(new ResultPolicy.Decision("REJECTED",false),ResultPolicy.failure("REGISTERED",false,true,2002,false));
    }
    @Test void confirmedReceiptIsNotLostBecauseOfLaterPermissionOrNetworkFailure(){
        for(int code:List.of(1002,1003,5000))assertEquals(new ResultPolicy.Decision("ACCEPTED",false),ResultPolicy.failure("ACCEPTED",false,false,code,true));
    }
    @Test void loginExpiryKeepsNeverSentCommandRetryable(){
        assertEquals(new ResultPolicy.Decision("REGISTERED",false),ResultPolicy.failure("REGISTERED",false,false,1002,false));
    }
    ObjectNode payload(){
        var p=new ObjectMapper().createObjectNode();p.put("woNo","WO-EXT");p.put("opSeq",10);p.put("empNo","EMP-0371");p.put("reportQty",1);p.put("ngQty",0);p.put("requestKey","terminal:EXT");p.put("prepHours",0);p.put("runHours",.10);p.putNull("disposition");p.putNull("defectItem");return p;
    }
    @Test void matchingReceiptRequiresAllIdentityAndQuantityFields(){
        var p=payload();var receipt=p.deepCopy().put("reportNo","REP-EXT");
        assertTrue(TerminalCommandService.matching(p,receipt));
        for(String key:List.of("woNo","opSeq","empNo","reportQty","ngQty","requestKey","reportNo","prepHours","runHours")){
            var incomplete=receipt.deepCopy();incomplete.remove(key);assertFalse(TerminalCommandService.matching(p,incomplete),key);
        }
        assertFalse(TerminalCommandService.matching(p,receipt.deepCopy().put("empNo","OTHER")));
        assertFalse(TerminalCommandService.matching(p,receipt.deepCopy().put("reportQty",2)));
    }
    @Test void decimalScaleDoesNotCauseFalseMismatch(){
        var p=payload();var receipt=p.deepCopy().put("reportNo","REP-EXT").put("prepHours",new java.math.BigDecimal("0.00")).put("runHours",new java.math.BigDecimal("0.100"));
        assertTrue(TerminalCommandService.matching(p,receipt));
        assertFalse(TerminalCommandService.matching(p,receipt.deepCopy().put("runHours",.11)));
    }
    @Test void workerScopeAndSupervisorScopeAreIndependent(){
        var worker=new Actor(1,"EMP-0371",List.of("OPERATOR"),"W03","");
        assertDoesNotThrow(()->worker.workshop("W03"));assertThrows(ApiFailure.class,()->worker.workshop("W02"));assertFalse(worker.manager());
        var supervisor=new Actor(2,"EMP-S",List.of("SUPERVISOR"),"全厂","");
        assertTrue(supervisor.manager());assertDoesNotThrow(()->supervisor.workshop("W02"));assertFalse(supervisor.has("OPERATOR"));
    }
}
