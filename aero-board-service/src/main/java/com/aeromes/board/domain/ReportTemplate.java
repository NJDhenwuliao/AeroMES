package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("report_template")
public class ReportTemplate {
    public java.util.Map<String,String> parseParameters(String range,String workshop) {
        com.aeromes.common.util.Rules.text(range,"统计区间");
        com.aeromes.board.control.PeriodRange period=com.aeromes.board.control.PeriodRange.parse(range);
        java.util.Map<String,String> params=new java.util.LinkedHashMap<>();params.put("statRange",range);if(workshop!=null&&!workshop.isBlank())params.put("workshop",workshop);
        if(paramDef==null||paramDef.isBlank())return params;
        try {
            var definition=new com.fasterxml.jackson.databind.ObjectMapper().readTree(paramDef);
            com.aeromes.common.util.Rules.require(definition.isObject(),"报表模板参数定义必须为对象");
            if(definition.has("date"))params.put("date",period.from().toString());
            if(definition.has("month"))params.put("month",java.time.YearMonth.from(period.from()).toString());
            if(definition.has("dateRange"))params.put("dateRange",period.from()+"~"+period.to());
            if(definition.has("week"))params.put("week",period.from()+"~"+period.to());
            return params;
        }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException("报表模板参数定义格式无效",e);}
    }

    @TableId(type = IdType.AUTO) private Long id;
    private String tplCode;
    private String tplName;
    private String paramDef;
    private String versionNo;
    private String periodType;
    private String department;
    private String formats;
    private String cronExpr;
    private Boolean enabled;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
