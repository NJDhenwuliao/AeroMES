package com.aeromes.board.boundary;
import com.aeromes.board.control.*;
import com.aeromes.board.domain.*;
import com.aeromes.board.mapper.*;
import com.aeromes.common.result.*;
import com.aeromes.common.context.UserContext;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.core.io.FileSystemResource;
import java.util.*;
import java.nio.file.Path;
@RestController @RequiredArgsConstructor public class ReportConfigBoundary {
    private final ReportGenerationAppService app;private final ReportTemplateMapper templates;private final ReportInstanceMapper instances;
    private final ProductionDataMapper production;
    @GetMapping("/report/data") public Result<List<ProductionData>> queryData(@RequestParam String source,@RequestParam(required=false) String dimension) {
        String scope=UserContext.scopedWorkshop(dimension);QueryWrapper<ProductionData> query=new QueryWrapper<ProductionData>().eq("data_source",source);
        if(scope!=null&&!scope.isBlank())query.eq("dimension",scope);
        return Result.ok(production.selectList(query.orderByDesc("collect_time").last("limit 100")).stream().filter(row->row.queryByCondition(source,scope)).toList());
    }
    @GetMapping("/report/template") public Result<List<ReportTemplate>> selectTemplate(){return Result.ok(templates.selectList(new QueryWrapper<ReportTemplate>().orderByAsc("tpl_code")));}
    @PostMapping("/report/parameters") public Result<Map<String,String>> setParameters(@RequestBody Map<String,String> cmd){ReportTemplate tpl=app.parseTemplate(cmd.get("tplCode"));PeriodRange.parse(cmd.get("statRange"));return Result.ok(tpl.parseParameters(cmd.get("statRange"),UserContext.scopedWorkshop(cmd.get("workshop"))));}
    @PostMapping("/report/preview") public Result<Map<String,Object>> previewConfirm(@RequestBody Map<String,String> cmd){return Result.ok(app.preview(cmd.get("tplCode"),cmd.get("statRange"),cmd.get("workshop")));}
    @PostMapping("/report/generate") public Result<ReportInstance> generateReport(@RequestBody Map<String,String> cmd){return Result.ok(app.generateReport(cmd.get("tplCode"),cmd.get("statRange"),cmd.get("fileFormat"),cmd.get("workshop")));}
    @PostMapping("/report/instance/{no}/retry") public Result<Void> retry(@PathVariable String no){app.retryReport(no);return Result.ok();}
    @PostMapping("/report/instance/{no}/archive") public Result<Void> archive(@PathVariable String no){app.archive(no);return Result.ok();}
    @GetMapping("/report/instance/{no}/download") public ResponseEntity<FileSystemResource> exportReport(@PathVariable String no){Path file=app.exportReport(no);return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.getFileName().toString()).build().toString()).contentType(MediaType.APPLICATION_OCTET_STREAM).body(new FileSystemResource(file));}
    @GetMapping("/report/instance/page") public Result<PageResult<ReportInstance>> page(@RequestParam(defaultValue="1") long page,@RequestParam(defaultValue="20") long size){QueryWrapper<ReportInstance> q=new QueryWrapper<>();String scope=UserContext.scopedWorkshop(null);if(scope!=null)q.eq("workshop",scope);PageResult<ReportInstance> result=PageResult.of(instances.selectPage(new Page<>(Math.max(1,page),Math.min(200,Math.max(1,size))),q.orderByDesc("id")));for(ReportInstance row:result.getRecords()){row.setDatasetJson(null);row.setFilePath(null);}return Result.ok(result);}
}
