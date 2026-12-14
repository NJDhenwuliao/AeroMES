package com.aeromes.labor.control;
import com.aeromes.api.feign.*;
import com.aeromes.api.dto.*;
import com.aeromes.common.sync.SyncHandler;
import static com.aeromes.common.util.Rules.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
@Component @RequiredArgsConstructor public class LaborSyncHandler implements SyncHandler {
    private final ProcessFeign process;private final OrderFeign orders;private final ObjectMapper json;
    public boolean supports(String type) {return "ASSIGNMENT".equals(type)||"ORDER_COST".equals(type);}
    public void handle(String type,String payload) throws Exception {
        if("ASSIGNMENT".equals(type))remote(process.assignment(json.readValue(payload,AssignmentDTO.class)));
        else remote(orders.adjustment(json.readValue(payload,OrderAdjustmentDTO.class)));
    }
}
