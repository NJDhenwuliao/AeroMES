package com.aeromes.process.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("report_record")
public class ReportRecord {
    private String requestKey,empNo,disposition,defectItem,remark,workshop;
    private LocalDate workDate;
    private Boolean reinspection;
    public void submit() { status="已提交"; revoked=false; reportTime=LocalDateTime.now(); }
    public void revoke() { com.aeromes.common.util.Rules.require(!Boolean.TRUE.equals(revoked),"报工已撤销"); status="已作废"; revoked=true; }
    public boolean fetchByPeriod(LocalDate from,LocalDate to) { return reportTime!=null && !reportTime.toLocalDate().isBefore(from) && !reportTime.toLocalDate().isAfter(to); }

    @TableId(type = IdType.AUTO) private Long id;
    private String reportNo;
    private String woNo;
    private Integer opSeq;
    private Integer reportQty;
    private Integer okQty;
    private Integer ngQty;
    private String reporter;
    private LocalDateTime reportTime;
    private BigDecimal prepHours;
    private BigDecimal runHours;
    private String status;
    private Boolean revoked;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
