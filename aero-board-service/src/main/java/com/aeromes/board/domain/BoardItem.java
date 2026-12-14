package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("board_item")
public class BoardItem {
    public void summarize(BigDecimal value) { status="汇总中";metricValue=value;refreshTime=LocalDateTime.now(); }
    public boolean validateCompleteness() { return metricKey!=null && metricValue!=null && dimensionValue!=null; }
    public void push() { com.aeromes.common.util.Rules.require(validateCompleteness(),"看板条目不完整");status="已生成";status="已发布"; }

    @TableId(type = IdType.AUTO) private Long id;
    private String itemNo;
    private String viewCode;
    private String dimension;
    private String dimensionValue;
    private String metricKey;
    private BigDecimal metricValue;
    private LocalDateTime refreshTime;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
