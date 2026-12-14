package com.aeromes.api.dto;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
@Data public class LaborReportDTO {
    private String reportNo,woNo,empNo,empName,opName,workshop;
    private Integer opSeq,okQty,ngQty;
    private LocalDate workDate;
    private BigDecimal prepHours,runHours;
    private Boolean revoked;
}
