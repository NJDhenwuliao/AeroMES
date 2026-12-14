package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;

@Data
@TableName("equipment_resource")
public class EquipmentResource {
    @TableId(type = IdType.AUTO) private Long id;
    private String equipmentCode;
    private String equipmentName;
    private String equipmentType;
    private BigDecimal ratedCapacity;
    private Integer deleted;
    /** 对应 UML：U4 设备资源.查可用产能()。 */
    public BigDecimal queryAvailableCapacity() { return ratedCapacity == null ? BigDecimal.ZERO : ratedCapacity; }
}
