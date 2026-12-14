package com.aeromes.board.control;
import com.aeromes.common.sync.SyncHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Lazy;
@Component public class ReportTaskHandler implements SyncHandler {
    private final ReportGenerationAppService app;private final ObjectMapper json;
    public ReportTaskHandler(@Lazy ReportGenerationAppService app,ObjectMapper json){this.app=app;this.json=json;}
    public boolean supports(String type){return "REPORT_GENERATE".equals(type);}
    public void handle(String type,String payload)throws Exception{app.renderArchive(json.readTree(payload).get("instanceNo").asText());}
}
