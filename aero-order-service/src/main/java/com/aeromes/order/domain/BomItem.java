package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("bom_item")
public class BomItem {
    @TableId private Long id;
    private String partNo;
    private String materialCode;
    private String materialName;
    private BigDecimal perQty;
    private String unit;
    private BigDecimal lossRate;
    private String materialType;
    private Integer leadTimeDays;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;

    /** UML U2：展开用量。损耗率为小数，数量保留四位。 */
    public BigDecimal expandQuantity(int planQty) {
        if (planQty <= 0 || perQty == null || perQty.signum() <= 0) throw new com.aeromes.common.exception.BizException(
                com.aeromes.common.exception.ErrorCode.PARAM_INVALID, "计划数量和单位用量必须为正数");
        return perQty.multiply(BigDecimal.valueOf(planQty)).multiply(BigDecimal.ONE.add(lossRate == null ? BigDecimal.ZERO : lossRate))
                .setScale(4, java.math.RoundingMode.HALF_UP);
    }
}
