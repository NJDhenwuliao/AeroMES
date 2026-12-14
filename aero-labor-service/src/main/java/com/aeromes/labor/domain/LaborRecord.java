package com.aeromes.labor.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("labor_record")
public class LaborRecord {
    private String sourceReport,workshop,auditedBy;
    private LocalDateTime auditedAt;
    private String settledBy;
    private LocalDateTime settledAt;
    public BigDecimal calculateValidHours() { validHours=com.aeromes.common.util.Rules.zero(prepHours).add(com.aeromes.common.util.Rules.zero(runHours)); return validHours; }
    public void submitAudit() { com.aeromes.common.util.Rules.require(java.util.List.of("待登记","已驳回").contains(status),"工时不能重复提交"); status="待审核"; }
    public BigDecimal includeCost(BigDecimal hourlyRate) { com.aeromes.common.util.Rules.require("已审核".equals(status),"工时未审核"); return calculateValidHours().multiply(rate).multiply(hourlyRate).setScale(2,java.math.RoundingMode.HALF_UP); }

    @TableId(type = IdType.AUTO) private Long id;
    private String laborNo;
    private LocalDate workDate;
    private String empNo;
    private String empName;
    private String woNo;
    private Integer opSeq;
    private String opName;
    private BigDecimal prepHours;
    private BigDecimal runHours;
    private BigDecimal validHours;
    private Integer okQty;
    private Integer ngQty;
    private String shift;
    private String status;
    private String abnormalNote;
    private String rejectReason;
    private BigDecimal rate;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
