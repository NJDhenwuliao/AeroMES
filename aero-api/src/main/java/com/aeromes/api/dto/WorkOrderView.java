package com.aeromes.api.dto;
import lombok.Data;
@Data
public class WorkOrderView {
    private java.time.LocalDate planStartDate;
    private java.time.LocalDate planEndDate;
    private java.time.LocalDate actualEndDate;
    private String priority;
    private Integer doneQty;
    private java.math.BigDecimal actualProgress;
    private Boolean expediteFlag;
    private String riskLevel;
    private String partName;
    private String woNo;
    private String partNo;
    private String status;
    private Integer planQty;
    private String workshop;
}
