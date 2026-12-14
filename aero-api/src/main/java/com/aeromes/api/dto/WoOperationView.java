package com.aeromes.api.dto;
import lombok.Data;
import java.math.BigDecimal;
@Data
public class WoOperationView {
    private String opCode;
    private Integer ngQty;
    private BigDecimal actualHours;
    private BigDecimal stdHours;
    private String hourUnit;
    private String equipmentType;
    private Boolean keyOp;
    private String assigneeId;
    private String assigneeName;
    private String workshop;
    private String holdReason;
    private java.time.LocalDateTime startTime;
    private java.time.LocalDateTime endTime;
    private Long revision;
    private Boolean transferred;
    private String woNo;
    private Integer opSeq;
    private String opName;
    private String status;
    private Integer planQty;
    private Integer doneQty;
    private Integer okQty;
    private BigDecimal planHours;
    private String workCenter;
}
