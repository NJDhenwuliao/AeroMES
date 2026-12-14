package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("quality_stat")
public class QualityStat {
    public void summarize(int input,int accepted,int rework,int scrap) { status="采集中";inQty=input;okQty=accepted;reworkQty=rework;scrapQty=scrap; }
    public BigDecimal calculatePassRate() { passRate=inQty==null||inQty==0?null:BigDecimal.valueOf(okQty*100d/inQty).setScale(2,java.math.RoundingMode.HALF_UP);return passRate; }
    public void report() { com.aeromes.common.util.Rules.require("已汇总".equals(status),"统计尚未审核汇总");status="已归档"; }

    @TableId(type = IdType.AUTO) private Long id;
    private String statNo;
    private String statPeriod;
    private String workshop;
    private Integer inQty;
    private Integer okQty;
    private Integer reworkQty;
    private Integer scrapQty;
    private Integer firstInputQty;
    private Integer firstOkQty;
    @com.fasterxml.jackson.annotation.JsonIgnore private String sourceJson;
    private String auditNote;
    private String auditedBy;
    private LocalDateTime auditedAt;
    @TableField(updateStrategy=FieldStrategy.ALWAYS) private BigDecimal passRate;
    @TableField(updateStrategy=FieldStrategy.ALWAYS) private BigDecimal firstPassRate;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
