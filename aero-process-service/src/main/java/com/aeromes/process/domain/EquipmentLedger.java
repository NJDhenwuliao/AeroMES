package com.aeromes.process.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("equipment_ledger")
public class EquipmentLedger {
    public boolean queryOccupancy() { return "占用".equals(availStatus); }
    public void lockCapacity(String woNo) { com.aeromes.common.util.Rules.require(!"停用".equals(availStatus),"设备已停用"); availStatus="占用"; currentWo=woNo; runState="运行中"; sinceTime=LocalDateTime.now(); }

    @TableId(type = IdType.AUTO) private Long id;
    private String equipmentCode;
    private String equipmentName;
    private String equipmentType;
    private String workCenter;
    private String workshop;
    private String runState;
    private String availStatus;
    private String currentWo;
    private String currentOperator;
    private LocalDateTime sinceTime;
    private BigDecimal utilRate;
    private LocalDate nextMaintain;
    private BigDecimal ratedCapacity;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
