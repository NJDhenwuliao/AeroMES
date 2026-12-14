package com.aeromes.process.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("inspection_record")
public class InspectionRecord {
    private Integer inspectedQty,reworkReported;
    private String reportNo,workshop;
    private Boolean reinspection;
    public void judgePass() { result="合格"; ngQty=0; }
    public void judgeRework() { com.aeromes.common.util.Rules.require(ngQty!=null && ngQty>0,"返工数必须大于零"); result="返工"; }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public InspectionRecord getOriginal() { return this; }

    @TableId(type = IdType.AUTO) private Long id;
    private String inspectNo;
    private String woNo;
    private Integer opSeq;
    private String inspectType;
    private String result;
    private Integer ngQty;
    private String defectItem;
    private String inspector;
    private LocalDateTime inspectTime;
    private String disposition;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
