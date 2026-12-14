package com.aeromes.process.control;
import com.aeromes.api.feign.*;
import com.aeromes.api.dto.*;
import com.aeromes.common.sync.SyncHandler;
import static com.aeromes.common.util.Rules.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.*;
@Component @RequiredArgsConstructor public class ProcessSyncHandler implements SyncHandler {
    private final OrderFeign orders; private final LaborFeign labor; private final ObjectMapper json;
    public boolean supports(String type) { return List.of("ORDER_PROGRESS","REPORT_LABOR","ORDER_ADJUST").contains(type); }
    public void handle(String type,String payload) throws Exception {
        switch(type) {
            case "ORDER_PROGRESS" -> remote(orders.applyProgress(json.readValue(payload,json.getTypeFactory().constructCollectionType(List.class,WoOperationView.class))));
            case "REPORT_LABOR" -> remote(labor.reportLabor(json.readValue(payload,LaborReportDTO.class)));
            case "ORDER_ADJUST" -> remote(orders.adjustment(json.readValue(payload,OrderAdjustmentDTO.class)));
            default -> throw new IllegalArgumentException(type);
        }
    }
}
