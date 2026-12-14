package com.aeromes.api.dto;
import lombok.Data;
import java.math.BigDecimal;
@Data public class OrderAdjustmentDTO {
    private Long commandVersion;
    private String commandKey,woNo,expediteLevel,riskLevel,occupySlot;
    private Boolean expediteFlag;
    private BigDecimal laborCostDelta,laborHoursDelta;
}
