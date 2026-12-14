package com.aeromes.material.domain;
import com.aeromes.common.exception.*;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** UML U3：领料明细。 */
@Data
@TableName("material_issue_line")
public class MaterialIssueLine {
    @TableId(type = IdType.AUTO) private Long id;
    private String issueNo;
    private Integer lineNo;
    private String materialCode;
    private BigDecimal demandQty;
    private BigDecimal applyQty;
    private BigDecimal issuedQty;
    private BigDecimal availableQty;
    private String checkResult;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;

    public void calculateQuota(BigDecimal totalQuota, BigDecimal alreadyApplied) {
        demandQty = totalQuota.subtract(alreadyApplied);
    }

    public void changeQuantity(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) throw new BizException(ErrorCode.PARAM_INVALID, "申请数量必须为正数");
        if (demandQty == null || quantity.compareTo(demandQty) > 0) throw new BizException(ErrorCode.QTY_OVERFLOW, "累计领料申请超出投料定额");
        applyQty = quantity;
    }
}
