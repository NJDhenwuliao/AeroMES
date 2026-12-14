package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("work_order")
public class WorkOrder {
    private LocalDate actualEndDate;
    private java.math.BigDecimal actualProgress;
    private java.math.BigDecimal laborCost;
    private String occupySlot;
    private String originalPriority;
    private java.math.BigDecimal approvedHours;
    public void accumulateDoneQty(int delta) { com.aeromes.common.util.Rules.require(delta>=0 && (doneQty==null?0:doneQty)+delta<=planQty,"工单完工数量越界"); doneQty=(doneQty==null?0:doneQty)+delta; }
    public void bindOccupancy(String slot) { occupySlot=slot; }
    public java.math.BigDecimal compareProgress() { return actualProgress==null?java.math.BigDecimal.ZERO:actualProgress; }
    public boolean fetchByPeriod(LocalDate from,LocalDate to) { return planEndDate!=null && !planEndDate.isBefore(from) && !planEndDate.isAfter(to); }

    @TableId private Long id;
    private String woNo;
    private String partNo;
    private Integer planQty;
    private String unit;
    private LocalDate planStartDate;
    private LocalDate planEndDate;
    private String status;
    private String priority;
    private String workshop;
    private String productionLine;
    private String sourceOrderNo;
    private String routeCode;
    private Integer doneQty;
    private Integer currentOpSeq;
    private String riskLevel;
    private Boolean expediteFlag;
    private String expediteLevel;
    private String remark;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;

    public void compileDraft() { status = "拟制"; }
    public void release() {
        if (!"待下达".equals(status)) throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.STATE_ILLEGAL, "仅待下达工单可以下达");
        status = "已下达";
    }
    public void hold() {
        if (!"投产中".equals(status)) throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.STATE_ILLEGAL, "仅投产中工单可以暂停");
        status = "暂停";
    }
    public void close() {
        if (!"已完工".equals(status)) throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.STATE_ILLEGAL, "仅已完工工单可以关闭");
        status = "已关闭";
    }
}
