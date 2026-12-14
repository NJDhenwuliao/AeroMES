package com.aeromes.process.dto;
import lombok.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
@Data @EqualsAndHashCode(callSuper=true) public class ReportCommand extends OperationCommand {
    @NotNull @Positive private Integer reportQty;
    @NotNull @PositiveOrZero private Integer ngQty=0;
    private Integer okQty;
    @NotNull @DecimalMin("0") @DecimalMax("12") @Digits(integer=2,fraction=2) private BigDecimal prepHours=BigDecimal.ZERO;
    @NotNull @DecimalMin("0") @DecimalMax("12") @Digits(integer=2,fraction=2) private BigDecimal runHours=BigDecimal.ZERO;
    @Size(max=80) private String requestKey;
    @Size(max=300) private String remark;
    @Size(max=20) private String disposition;
    @Size(max=120) private String defectItem;
}
