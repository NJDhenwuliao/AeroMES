package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("report_dataset")
public class ReportDataset {
    public void aggregateData(int count) { com.aeromes.common.util.Rules.require(count>=0,"记录数不能为负");recordCount=count; }
    @TableId(type = IdType.AUTO) private Long id;
    private String datasetCode;
    private String instanceNo;
    private String fetchCondition;
    private Integer recordCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
