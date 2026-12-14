package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDate;

/** 对应 UML：U2 销售订单。 */
@Data
@TableName("sales_order")
public class SalesOrder {
    @TableId(type = IdType.AUTO) private Long id;
    private String orderNo;
    private String customerName;
    private LocalDate deliveryDate;
    private String partNo;
    private Integer plannedQty;
    private String orderStatus;
    public LocalDate queryDeliveryDate() { return deliveryDate; }
}
