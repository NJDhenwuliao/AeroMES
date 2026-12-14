package com.aeromes.process.dto;
import lombok.Data;
import jakarta.validation.constraints.*;
@Data public class OperationCommand {
    @NotBlank private String woNo;
    @NotNull @Positive private Integer opSeq;
    @Size(max=300) private String holdReason;
    @Size(max=40) private String empNo;
}
