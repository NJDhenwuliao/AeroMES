package com.aeromes.process.dto;
import lombok.Data;
import lombok.EqualsAndHashCode;
import jakarta.validation.constraints.*;
@Data @EqualsAndHashCode(callSuper=true)
public class ScrapApprovalCommand extends OperationCommand {
    @NotNull @Positive private Integer ngQty;
    @NotBlank @Size(max=300) private String reason;
}
