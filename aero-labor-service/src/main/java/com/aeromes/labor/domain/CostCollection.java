package com.aeromes.labor.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("cost_collection")
public class CostCollection {
    public void summarizeCost(BigDecimal amount) { laborCost=com.aeromes.common.util.Rules.zero(laborCost).add(amount); }
    @TableId(type = IdType.AUTO) private Long id;
    private String collectMonth;
    private String woNo;
    private BigDecimal laborCost;
    private BigDecimal laborRate;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
