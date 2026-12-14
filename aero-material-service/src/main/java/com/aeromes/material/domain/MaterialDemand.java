package com.aeromes.material.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("material_demand")
public class MaterialDemand {
    @TableId private Long id;
    private String woNo;
    private String materialCode;
    private BigDecimal perQty;
    private BigDecimal lossRate;
    private BigDecimal demandQty;
    private BigDecimal onHandQty;
    private BigDecimal availQty;
    private String kitFlag;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
