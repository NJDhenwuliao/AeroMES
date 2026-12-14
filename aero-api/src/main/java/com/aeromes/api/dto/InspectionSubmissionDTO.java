package com.aeromes.api.dto;
import jakarta.validation.constraints.*;
import lombok.Data;
@Data public class InspectionSubmissionDTO {
    @NotBlank private String woNo;
    @NotNull @Positive private Integer opSeq;
    @NotBlank private String inspectType;
    @NotBlank private String result;
    @NotNull @PositiveOrZero private Integer ngQty=0;
    @Size(max=120) private String defectItem;
    private String disposition;
    private Boolean scrapConfirmed=false;
}
