package com.aeromes.board.control;
import com.aeromes.api.feign.*;
import com.aeromes.api.dto.*;
import com.aeromes.common.sync.SyncHandler;
import static com.aeromes.common.util.Rules.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
@Component @RequiredArgsConstructor public class BoardSyncHandler implements SyncHandler {
    private final OrderFeign orders;private final ProcessFeign process;private final ObjectMapper json;
    public boolean supports(String type){return "EXPEDITE".equals(type)||"RISK".equals(type);}
    public void handle(String type,String payload) throws Exception {OrderAdjustmentDTO command=json.readValue(payload,OrderAdjustmentDTO.class);remote(orders.adjustment(command));if("EXPEDITE".equals(type))remote(process.adjustSchedule(command));}
}
