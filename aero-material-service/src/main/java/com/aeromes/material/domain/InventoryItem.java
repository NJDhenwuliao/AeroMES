package com.aeromes.material.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("inventory_item")
public class InventoryItem {
    @TableId(type = IdType.AUTO) private Long id;
    private String materialCode;
    private String materialName;
    private String warehouseCode;
    private BigDecimal onHandQty;
    private BigDecimal lockedQty;
    private BigDecimal safetyStock;
    private String unit;
    private String location;
    private Boolean belowSafety;
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
    public BigDecimal checkAvailable() { return onHandQty.subtract(lockedQty == null ? BigDecimal.ZERO : lockedQty); }
    public void deductStock(BigDecimal quantity, boolean reserved) {
        BigDecimal available = reserved ? onHandQty : checkAvailable();
        if (quantity == null || quantity.signum() <= 0 || quantity.compareTo(available) > 0) throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.STOCK_NOT_ENOUGH, "库存不足：" + materialCode);
        onHandQty = onHandQty.subtract(quantity);
        if (reserved) lockedQty = lockedQty.subtract(quantity);
        belowSafety = checkAvailable().compareTo(safetyStock == null ? BigDecimal.ZERO : safetyStock) < 0;
    }
}
