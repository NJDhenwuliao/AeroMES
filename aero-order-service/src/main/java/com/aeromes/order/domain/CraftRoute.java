package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.aeromes.common.exception.BizException;
import com.aeromes.common.exception.ErrorCode;
import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("craft_route")
public class CraftRoute {
    @TableId(type = IdType.AUTO) private Long id;
    private String routeCode;
    private String routeName;
    private String partCategoryCode;
    private String partNo;
    private String versionNo;
    private String status;
    private LocalDate effectiveDate;
    private String preparedBy;
    private String approvedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
 public void submitApproval() { if (!"拟制".equals(status)) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅拟制路线可以提交审批"); status = "待审批"; }
 public void publish() { if (!"待审批".equals(status)) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅待审批路线可以批准生效"); status = "已生效"; }
 public void disable() { if (!"已生效".equals(status)) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅已生效路线可以停用"); status = "已停用"; }
 public void discard() { if (!"已停用".equals(status)) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅已停用路线可以废弃"); status = "已废弃"; }
}
