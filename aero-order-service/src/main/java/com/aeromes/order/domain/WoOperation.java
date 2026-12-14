package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("wo_operation")
public class WoOperation {
    private Long revision;
    private String equipmentType;
    private String hourUnit;
    private BigDecimal stdHours;
    public BigDecimal queryStdHours() { return stdHours==null?planHours:stdHours; }

    @TableId private Long id;
    private String woNo;
    private Integer opSeq;
    private String opCode;
    private String opName;
    private BigDecimal planHours;
    private String status;
    private Integer planQty;
    private Integer doneQty;
    private Integer okQty;
    private Integer ngQty;
    private BigDecimal actualHours;
    private String workCenter;
    private String equipmentCode;
    private String toolingCode;
    private String assigneeId;
    private String assigneeName;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String holdReason;
    private Boolean keyOp;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;

    /** UML U2：排定顺序。U5 开工报工与转下道在下一阶段实现。 */
    public void arrangeSequence(int sequence) {
        if (sequence <= 0) throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.PARAM_INVALID, "工序号必须为正数");
        opSeq = sequence;
    }
}
