package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("report_instance")
public class ReportInstance {
    private String workshop,parameters,datasetJson;
    public void generate() { com.aeromes.common.util.Rules.require(java.util.List.of("待生成","生成失败").contains(status),"报表不能重复生成");status="数据采集中";genTime=LocalDateTime.now(); }
    public void render() { com.aeromes.common.util.Rules.require("数据采集中".equals(status),"尚未采集数据");status="渲染中"; }
    public void archive() { com.aeromes.common.util.Rules.require("已生成".equals(status),"报表尚未生成");status="已归档"; }

    @TableId(type = IdType.AUTO) private Long id;
    private String instanceNo;
    private String tplCode;
    private String statRange;
    private LocalDateTime genTime;
    private String status;
    private String failReason;
    private Integer retryCount;
    private String fileFormat;
    private Long fileSize;
    private String filePath;
    private String operator;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
