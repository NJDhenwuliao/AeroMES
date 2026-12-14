package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("expedite_measure")
public class ExpediteMeasure {
    private String workshop;
    public void register() { com.aeromes.common.util.Rules.text(measureDesc,"赶工措施");approveStatus="待审批"; }
    public void approve(boolean pass,String reason) { com.aeromes.common.util.Rules.require("待审批".equals(approveStatus),"措施已审批");if(!pass)com.aeromes.common.util.Rules.text(reason,"驳回原因");approveStatus=pass?"已批准":"已驳回";rejectReason=reason; }

    @TableId(type = IdType.AUTO) private Long id;
    private String measureNo;
    private String alertNo;
    private String woNo;
    private String expediteLevel;
    private String measureDesc;
    private String extraShift;
    private Integer recoverDays;
    private BigDecimal extraCost;
    private String resourcePlan;
    private String owner;
    private LocalDate expectEnd;
    private String approveStatus;
    private String rejectReason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
