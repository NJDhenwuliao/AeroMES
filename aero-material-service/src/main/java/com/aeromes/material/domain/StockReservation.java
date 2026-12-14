package com.aeromes.material.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;

@Data
@TableName("stock_reservation")
public class StockReservation {
    @TableId(type = IdType.AUTO) private Long id;
    private String woNo;
    private String materialCode;
    private String warehouseCode;
    private BigDecimal reservedQty;
    private BigDecimal remainingQty;
}
