package com.aeromes.material.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;

@Data
@TableName("feeding_list")
public class FeedingList {
    @TableId(type = IdType.AUTO) private Long id;
    private String woNo;
    private String materialCode;
    private BigDecimal quotaQty;
    private BigDecimal issuedQty;
    private Integer deleted;
    /** 对应 UML：U3 投料清单.按工单展开()。 */
    public void expandByWorkOrder(String woNo, String materialCode, BigDecimal quotaQty) {
        this.woNo = woNo; this.materialCode = materialCode;
        this.quotaQty = quotaQty; this.issuedQty = BigDecimal.ZERO;
    }
}
