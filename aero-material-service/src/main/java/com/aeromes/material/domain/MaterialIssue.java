package com.aeromes.material.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.*;

@Data
@TableName("material_issue")
public class MaterialIssue {
    @TableId(type = IdType.AUTO) private Long id;
    private String issueNo;
    private String woNo;
    private Integer opSeq;
    private String issuer;
    private String team;
    private LocalDate issueDate;
    private String warehouseCode;
    private String status;
    private String rejectReason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
    public void submit() { requireState("新建"); status = "已提交"; }
    public void approve() { requireState("已提交"); status = "已审批"; }
    public void close() { requireState("已发料"); status = "已关闭"; }
    private void requireState(String expected) {
        if (!expected.equals(status)) throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.STATE_ILLEGAL, "领料单当前状态为" + status + "，要求" + expected);
    }
}
