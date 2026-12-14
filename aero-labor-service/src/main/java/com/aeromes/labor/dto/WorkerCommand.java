package com.aeromes.labor.dto;
import lombok.Data;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.math.BigDecimal;
@Data public class WorkerCommand {
    @NotBlank @Size(max=20) private String empNo;
    @NotBlank @Size(max=40) private String empName;
    @Size(max=40) private String team;
    @Size(max=20) private String skillGrade;
    @NotBlank @Size(max=120) private String skills;
    @Size(max=80) private String certificate;
    private LocalDate certificateValidUntil;
    @NotBlank @Size(max=60) private String workshop;
    @NotNull @DecimalMin("1") @DecimalMax("12") @Digits(integer=2,fraction=1) private BigDecimal ratedHours=BigDecimal.valueOf(8);
    @NotNull private Boolean onDuty=true;
}
