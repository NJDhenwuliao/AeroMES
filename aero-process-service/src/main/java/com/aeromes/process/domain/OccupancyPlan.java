package com.aeromes.process.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("occupancy_plan")
public class OccupancyPlan {
    public boolean checkConflict(LocalDateTime start,LocalDateTime end,LocalDateTime otherStart,LocalDateTime otherEnd) { return start.isBefore(otherEnd) && end.isAfter(otherStart); }
    public void changeSlot(String slot) { com.aeromes.common.util.Rules.text(slot,"计划时段"); planSlot=slot; }

    @TableId(type = IdType.AUTO) private Long id;
    private String occupancyNo;
    private String planSlot;
    private BigDecimal occupyCapacity;
    private String purpose;
    private String equipmentCode;
    private String woNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
