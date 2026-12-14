package com.aeromes.material.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("replenish_alert")
public class ReplenishAlert {
    @TableId(type = IdType.AUTO) private Long id;
    private String materialCode;
    private String warehouseCode;
    private BigDecimal currentQty;
    private BigDecimal safetyQty;
    private Boolean handled;
    private LocalDateTime createdAt;
    private Integer deleted;
}
