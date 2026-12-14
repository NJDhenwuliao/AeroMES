package com.aeromes.process.dto;
import lombok.*;
import jakarta.validation.constraints.*;
@Data @EqualsAndHashCode(callSuper=true) public class InspectionCommand extends OperationCommand {
    @NotBlank private String inspectType;
    @NotBlank private String result;
    @NotNull @PositiveOrZero private Integer ngQty=0;
    @Size(max=120) private String defectItem;
    @Size(max=20) private String disposition;
    private Boolean scrapConfirmed=false;
}
