package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("defect_summary")
public class DefectSummary {
    public void accumulateDefect(int qty) { com.aeromes.common.util.Rules.require(qty>=0,"不良数不能为负");defectQty=(defectQty==null?0:defectQty)+qty; }
    @TableId(type = IdType.AUTO) private Long id;
    private String statNo;
    private String defectCode;
    private String defectName;
    private Integer defectQty;
    private BigDecimal ratio;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
