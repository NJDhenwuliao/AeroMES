package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.IdType;
import com.aeromes.common.exception.BizException;
import com.aeromes.common.exception.ErrorCode;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("part")
public class Part {
    public Part queryPartInfo() { return this; }
    @TableId(type = IdType.AUTO) private Long id;
    private String partNo;
    private String partName;
    private String categoryCode;
    private String drawingNo;
    private String versionNo;
    private String material;
    private String blankSpec;
    private BigDecimal quotaKg;
    private BigDecimal netWeightKg;
    private BigDecimal lossRate;
    private String craftType;
    private String aircraftType;
    private String routeCode;
    private LocalDate effectiveDate;
    private String frozenReason;
    private String status;
    private String createdBy;
    private LocalDateTime createdAt;
    private String updatedBy;
    private LocalDateTime updatedAt;
    private Integer deleted;

    public void submitAudit() {
        if (!"草稿".equals(status)) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅草稿零件可以提交审核");
        status = "待审核";
    }

    public void publish() {
        if (!"待审核".equals(status)) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅待审核零件可以发布");
        status = "已发布";
    }

    public void freeze() {
        if (!"已发布".equals(status)) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅已发布零件可以冻结");
        status = "已冻结";
    }

    public void voidPart() {
        if (!"已发布".equals(status)) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅已发布零件可以作废");
        status = "已作废";
    }
}
