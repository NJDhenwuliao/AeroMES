package com.aeromes.board.control;
import com.aeromes.board.boundary.DataSourceAdapterBoundary;
import com.aeromes.board.domain.*;
import com.aeromes.board.mapper.*;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.sync.SyncTaskService;
import com.aeromes.common.util.SeqGenerator;
import static com.aeromes.common.util.Rules.*;
import static com.aeromes.board.boundary.DataSourceAdapterBoundary.rows;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import com.lowagie.text.Document;
import com.lowagie.text.PageSize;
import com.lowagie.text.Font;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.*;
import java.util.*;
import java.time.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.*;

@Service @RequiredArgsConstructor public class ReportGenerationAppService {
    private final ReportTemplateMapper templates;private final ReportInstanceMapper instances;private final ReportDatasetMapper datasets;
    private final DataSourceAdapterBoundary source;private final BoardPushAppService board;private final SeqGenerator seq;private final SyncTaskService tasks;
    private final ObjectMapper json;private final JdbcTemplate jdbc;
    private final ProductionDataMapper production;
    private final org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Value("${aero.report.store-dir:./data/reports}") private String storeDir;
    @Value("${aero.report.font-path:C:/Windows/Fonts/simsun.ttc,0}") private String fontPath;
    public ReportTemplate parseTemplate(String code) {ReportTemplate template=templates.selectOne(new QueryWrapper<ReportTemplate>().eq("tpl_code",code));require(template!=null&&Boolean.TRUE.equals(template.getEnabled()),"模板不存在或未启用");return template;}
    @Transactional public ReportInstance generateReport(String code,String range,String format,String workshop) {
        ReportTemplate template=parseTemplate(code);PeriodRange.parse(range);String type=Objects.toString(format,"PDF").toUpperCase(Locale.ROOT);require(List.of("PDF","XLSX","DOCX","CSV").contains(type),"不支持的文件格式");
        require(Arrays.stream(Objects.toString(template.getFormats(),"").split(",")).map(String::trim).anyMatch(type::equals),"模板不支持此文件格式");
        ReportInstance row=new ReportInstance();row.setTplCode(code);row.setStatRange(range);row.setFileFormat(type);row.setWorkshop(UserContext.scopedWorkshop(workshop));row.setOperator(UserContext.getEmpName());row.setStatus("待生成");row.setRetryCount(0);
        do{row.setInstanceNo(seq.next("RPT"));}while(instances.selectCount(new QueryWrapper<ReportInstance>().eq("instance_no",row.getInstanceNo()))>0);
        try{row.setParameters(json.writeValueAsString(template.parseParameters(range,row.getWorkshop())));}catch(Exception e){throw new IllegalArgumentException(e);}instances.insert(row);tasks.enqueue("report:"+row.getInstanceNo()+":0","REPORT_GENERATE",Map.of("instanceNo",row.getInstanceNo()));return row;
    }
    public Map<String,Object> aggregateData(ReportInstance instance) {
        PeriodRange range=PeriodRange.parse(instance.getStatRange());Map<String,Object> original=source.extractRealtime(instance.getWorkshop(),true);Map<String,Object> filtered=new LinkedHashMap<>();
        filtered.put("orders",rows(original.get("orders")).stream().filter(row->range.contains(row.get("planEndDate"))).toList());
        filtered.put("reports",rows(original.get("reports")).stream().filter(row->range.contains(row.get("reportTime"))&&!Boolean.TRUE.equals(row.get("revoked"))).toList());
        filtered.put("inspections",rows(original.get("inspections")).stream().filter(row->range.contains(row.get("inspectTime"))).toList());
        filtered.put("labor",rows(original.get("labor")).stream().filter(row->range.contains(row.get("workDate"))).toList());
        filtered.put("material",rows(original.get("material")).stream().filter(row->range.contains(row.get("opTime"))).toList());
        filtered.put("equipment",original.get("equipment"));filtered.put("otd",board.getOtdStat(original,range));filtered.put("collectedAt",original.get("collectedAt"));
        ProductionData snapshot=new ProductionData();snapshot.setDataSource("order/process/labor/material");snapshot.setDimension(Objects.toString(instance.getWorkshop(),"全厂"));snapshot.setCollectTime(LocalDateTime.now());
        try{snapshot.setPayload(json.writeValueAsString(filtered));}catch(Exception e){throw new IllegalArgumentException(e);}
        production.insert(snapshot);
        return filtered;
    }
    public Map<String,Object> preview(String code,String range,String workshop) {parseTemplate(code);ReportInstance row=new ReportInstance();row.setTplCode(code);row.setStatRange(range);row.setWorkshop(UserContext.scopedWorkshop(workshop));return aggregateData(row);}
    public void renderArchive(String no) {
        var transaction=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try { transaction.executeWithoutResult(status->renderInTransaction(no)); }
        catch(Exception | LinkageError failure) {
            transaction.executeWithoutResult(status->{
                jdbc.queryForList("select id from report_instance where instance_no=? for update",no);
                ReportInstance row=instances.selectOne(new QueryWrapper<ReportInstance>().eq("instance_no",no));
                if(row==null || java.util.List.of("已生成","已归档").contains(row.getStatus()))return;
                row.setStatus("生成失败");String reason=Objects.toString(failure.getMessage(),failure.getClass().getSimpleName());
                row.setFailReason(reason.substring(0,Math.min(300,reason.length())));instances.updateById(row);
            });
        }
    }
    private void renderInTransaction(String no) {
        jdbc.queryForList("select id from report_instance where instance_no=? for update",no);ReportInstance row=instances.selectOne(new QueryWrapper<ReportInstance>().eq("instance_no",no));require(row!=null,"报表不存在");
        if(List.of("已生成","已归档").contains(row.getStatus()))return;
        Path temporary=null;
        try {
            row.generate();instances.updateById(row);ReportTemplate template=parseTemplate(row.getTplCode());
            Map<String,Object> data=aggregateData(row);row.setDatasetJson(json.writeValueAsString(data));row.render();instances.updateById(row);
            ReportDataset dataset=new ReportDataset();dataset.setDatasetCode("DS-"+row.getTplCode());dataset.setInstanceNo(no);dataset.setFetchCondition(row.getParameters());dataset.aggregateData(data.values().stream().filter(v->v instanceof java.util.List).mapToInt(v->((java.util.List<?>)v).size()).sum());datasets.insert(dataset);
            Path root=Paths.get(storeDir).toAbsolutePath().normalize();Files.createDirectories(root);Path output=root.resolve(no+"."+row.getFileFormat().toLowerCase(Locale.ROOT));temporary=root.resolve(no+".part");
            java.util.List<java.util.List<String>> table=table(template,row,data);
            switch(row.getFileFormat()) {
                case "XLSX" -> writeExcel(temporary,table);
                case "DOCX" -> writeWord(temporary,template.getTplName(),table);
                case "PDF" -> writePdf(temporary,template.getTplName(),table);
                case "CSV" -> writeCsv(temporary,table);
                default -> throw new IllegalArgumentException("文件格式无效");
            }
            Files.move(temporary,output,StandardCopyOption.REPLACE_EXISTING);row.setFilePath(output.toString());row.setFileSize(Files.size(output));row.setStatus("已生成");row.setFailReason("");instances.updateById(row);
        }catch(Exception e){
            if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ignored){}
            throw new IllegalStateException(Objects.toString(e.getMessage(),"报表生成失败"),e);
        }
    }
    private java.util.List<java.util.List<String>> table(ReportTemplate template,ReportInstance instance,Map<String,Object> data) {
        java.util.List<java.util.List<String>> table=new ArrayList<>();table.add(java.util.List.of(template.getTplName(),"统计区间",instance.getStatRange(),"数据采集",Objects.toString(data.get("collectedAt"),"")));table.add(java.util.List.of("车间",Objects.toString(instance.getWorkshop(),"全厂"),"模板版本",Objects.toString(template.getVersionNo(),"")));
        String name=template.getTplName();java.util.List<String> keys;
        if(name.contains("工时"))keys=java.util.List.of("labor");else if(name.contains("物料"))keys=java.util.List.of("material");else if(name.contains("质量"))keys=java.util.List.of("inspections");else if(name.contains("设备"))keys=java.util.List.of("equipment");else keys=java.util.List.of("orders","reports","inspections","labor","material");
        Map<String,String> labels=Map.of("orders","工单进度（计划交期位于区间）","reports","工序报工（报工时间位于区间）","inspections","检验凭证（检验时间位于区间）","labor","工时登记（工作日期位于区间）","material","物料流水（出入库时间位于区间）","equipment","设备当前状态（采集时刻）");
        for(String key:keys){table.add(java.util.List.of(labels.get(key)));java.util.List<Map<String,Object>> records=rows(data.get(key));if(records.isEmpty()){table.add(java.util.List.of("该区间无记录"));continue;}
            java.util.List<String> columns=switch(key){case "orders"->java.util.List.of("woNo","partNo","planQty","doneQty","status","workshop","planEndDate","actualEndDate");case "reports"->java.util.List.of("reportNo","woNo","opSeq","reportQty","okQty","ngQty","reporter","reportTime");case "inspections"->java.util.List.of("inspectNo","woNo","opSeq","inspectedQty","ngQty","result","defectItem","inspectTime");case "labor"->java.util.List.of("laborNo","empName","woNo","opSeq","workDate","validHours","status");case "material"->java.util.List.of("woNo","materialCode","qty","txnType","opTime");default->java.util.List.of("equipmentCode","equipmentName","workshop","runState","availStatus","utilRate");};
            table.add(columns.stream().map(c->LABELS.getOrDefault(c,c)).toList());for(Map<String,Object> record:records)table.add(columns.stream().map(c->Objects.toString(record.get(c),"—")).toList());
        }
        Map<String,Object> otd=(Map<String,Object>)data.get("otd");table.add(java.util.List.of("准时交付率",Objects.toString(otd.get("otdRate"),"无到期工单"),"到期工单",otd.get("dueCount").toString(),"按时完工",otd.get("onTimeCount").toString()));table.add(java.util.List.of("OTD口径：统计区间内截至今日到期工单，剔除已批准赶工与已取消工单。"));return table;
    }
    private static final Map<String,String> LABELS=Map.ofEntries(Map.entry("woNo","工单号"),Map.entry("partNo","零件编码"),Map.entry("planQty","计划数"),Map.entry("doneQty","完工数"),Map.entry("status","状态"),Map.entry("workshop","车间"),Map.entry("planEndDate","计划交期"),Map.entry("actualEndDate","实际完工"),Map.entry("reportNo","报工单号"),Map.entry("opSeq","工序"),Map.entry("reportQty","报工数"),Map.entry("okQty","合格数"),Map.entry("ngQty","不良数"),Map.entry("reporter","报工人"),Map.entry("reportTime","报工时间"),Map.entry("inspectNo","检验单"),Map.entry("inspectedQty","交检数"),Map.entry("result","结论"),Map.entry("defectItem","不良项"),Map.entry("inspectTime","检验时间"),Map.entry("laborNo","工时单"),Map.entry("empName","姓名"),Map.entry("workDate","工作日"),Map.entry("validHours","有效工时"),Map.entry("materialCode","物料编码"),Map.entry("qty","数量变动"),Map.entry("txnType","流水类型"),Map.entry("opTime","业务时间"),Map.entry("equipmentCode","设备编码"),Map.entry("equipmentName","设备名称"),Map.entry("runState","运行状态"),Map.entry("availStatus","可用状态"),Map.entry("utilRate","利用率"));
    private void writeExcel(Path path,java.util.List<java.util.List<String>> table)throws IOException {try(XSSFWorkbook book=new XSSFWorkbook();OutputStream out=Files.newOutputStream(path)){var sheet=book.createSheet("生产报表");int i=0;for(var line:table){var row=sheet.createRow(i++);for(int c=0;c<line.size();c++)row.createCell(c).setCellValue(line.get(c));}for(int c=0;c<8;c++)sheet.setColumnWidth(c,24*256);sheet.createFreezePane(0,3);book.write(out);}}
    private void writeWord(Path path,String title,java.util.List<java.util.List<String>> table)throws IOException {try(XWPFDocument doc=new XWPFDocument();OutputStream out=Files.newOutputStream(path)){XWPFRun heading=doc.createParagraph().createRun();heading.setText(title);heading.setBold(true);heading.setFontSize(18);for(var line:table){XWPFRun run=doc.createParagraph().createRun();run.setFontFamily("宋体");run.setFontSize(10);run.setText(String.join("  |  ",line));}doc.write(out);}}
    private void writePdf(Path path,String title,java.util.List<java.util.List<String>> table)throws Exception {
        try(OutputStream out=Files.newOutputStream(path)) {
            Document doc=new Document(PageSize.A4.rotate(),24,24,24,24);
            PdfWriter.getInstance(doc,out);doc.open();
            try {
                BaseFont base=BaseFont.createFont(fontPath,BaseFont.IDENTITY_H,BaseFont.EMBEDDED);
                Font font=new Font(base,8);doc.add(new Paragraph(title,new Font(base,17)));
                int index=0;
                while(index<table.size()) {
                    var first=table.get(index);
                    if(first.size()==1) {
                        Paragraph heading=new Paragraph(first.get(0),new Font(base,10));
                        heading.setSpacingBefore(10);heading.setSpacingAfter(4);doc.add(heading);index++;continue;
                    }
                    int columns=first.size();
                    PdfPTable grid=new PdfPTable(columns);grid.setWidthPercentage(100);grid.setSpacingBefore(4);
                    // 一节使用同一张表，分页时重复表头；禁止把同一行文字拆散到两页。
                    grid.setSplitRows(false);
                    boolean header=List.of("工单号","报工单号","检验单","工时单","设备编码").contains(first.get(0));
                    if(header)grid.setHeaderRows(1);
                    int rowIndex=0;
                    while(index<table.size()&&table.get(index).size()==columns) {
                        for(String value:table.get(index++)) {
                            String display=value.matches("\\d{4}-\\d{2}-\\d{2}[T ].*")?value.substring(0,Math.min(19,value.length())).replace('T',' '):value;
                            PdfPCell cell=new PdfPCell(new Phrase(display,font));cell.setPadding(4);
                            if(header&&rowIndex==0)cell.setBackgroundColor(new java.awt.Color(234,242,250));
                            grid.addCell(cell);
                        }
                        rowIndex++;
                    }
                    doc.add(grid);
                }
            } finally {doc.close();}
        }
    }
    private void writeCsv(Path path,java.util.List<java.util.List<String>> table)throws IOException {StringBuilder csv=new StringBuilder("\uFEFF");for(var row:table){csv.append(String.join(",",row.stream().map(s->{String value=s.matches("^[=+@-].*")?"'"+s:s;return "\""+value.replace("\"","\"\"")+"\"";}).toList())).append("\r\n");}Files.writeString(path,csv,StandardCharsets.UTF_8);}
    @Transactional public void retryReport(String no){jdbc.queryForList("select id from report_instance where instance_no=? for update",no);ReportInstance row=get(no);require("生成失败".equals(row.getStatus()),"仅生成失败报表可重试");row.setStatus("待生成");row.setRetryCount(zero(row.getRetryCount())+1);instances.updateById(row);tasks.enqueue("report:"+no+":"+row.getRetryCount(),"REPORT_GENERATE",Map.of("instanceNo",no));}
    public ReportInstance get(String no){ReportInstance row=instances.selectOne(new QueryWrapper<ReportInstance>().eq("instance_no",no));require(row!=null,"报表不存在");scope(row.getWorkshop());return row;}
    public Path exportReport(String no){ReportInstance row=get(no);require(List.of("已生成","已归档").contains(row.getStatus()),"报表尚未生成");require(row.getFilePath()!=null,"历史报表无实际文件，请重新生成");Path root=Paths.get(storeDir).toAbsolutePath().normalize(),file=Paths.get(row.getFilePath()).toAbsolutePath().normalize();require(file.startsWith(root)&&Files.isRegularFile(file),"报表文件不存在");return file;}
    @Transactional public void archive(String no){ReportInstance row=get(no);row.archive();instances.updateById(row);}
}
