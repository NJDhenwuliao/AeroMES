package com.aeromes.labor.dto;
import lombok.Data;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.math.BigDecimal;
@Data public class LaborCommand {
    private String laborNo;
    @NotBlank private String woNo;
    @NotNull @Positive private Integer opSeq;
    @NotBlank private String empNo;
    @NotNull private LocalDate workDate;
    @NotNull @DecimalMin("0") @DecimalMax("12") @Digits(integer=2,fraction=2) private BigDecimal prepHours=BigDecimal.ZERO;
    @NotNull @DecimalMin("0") @DecimalMax("12") @Digits(integer=2,fraction=2) private BigDecimal runHours=BigDecimal.ZERO;
    @Size(max=300) private String abnormalNote;
    private String shift;
    @PositiveOrZero private Integer okQty=0,ngQty=0;
}
