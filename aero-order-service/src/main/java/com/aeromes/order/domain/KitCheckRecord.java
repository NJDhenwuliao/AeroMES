package com.aeromes.order.domain;
import com.aeromes.api.dto.DemandExpandDTO;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/** 对应 UML：U2 齐套检查记录。 */
@Data
@TableName("kit_check_record")
public class KitCheckRecord {
    @TableId(type = IdType.AUTO) private Long id;
    private String woNo;
    private LocalDateTime checkTime;
    private BigDecimal kitRate;
    private String shortageItems;

    /** 对应 UML：U2 齐套检查记录.计算齐套率()。 */
    public void calculateKitRate(List<DemandExpandDTO> demands) {
        checkTime = LocalDateTime.now();
        long ready = demands.stream().filter(d -> !"缺口".equals(d.getKitFlag())).count();
        kitRate = demands.isEmpty() ? BigDecimal.ZERO : BigDecimal.valueOf(ready * 100).divide(BigDecimal.valueOf(demands.size()), 2, RoundingMode.HALF_UP);
        shortageItems = demands.stream().filter(d -> "缺口".equals(d.getKitFlag())).map(DemandExpandDTO::getMaterialCode).collect(Collectors.joining(","));
    }
}
