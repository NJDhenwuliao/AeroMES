package com.aeromes.material.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("stock_transaction")
public class StockTransaction {
    @TableId(type = IdType.AUTO) private Long id;
    private String materialCode;
    private String warehouseCode;
    private String changeType;
    private BigDecimal changeQty;
    private BigDecimal beforeQty;
    private BigDecimal afterQty;
    private String refNo;
    private String operator;
    private LocalDateTime opTime;
    private Integer deleted;
}
