package com.aeromes.labor.dto;
import lombok.Data;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;
@Data public class AssignmentCommand {
    @NotBlank private String woNo;
    @NotNull @Positive private Integer opSeq;
    @NotBlank private String empNo;
    @NotNull @Positive private Integer assignQty;
    @NotNull @JsonFormat(pattern="yyyy-MM-dd HH:mm:ss") private LocalDateTime planStart;
    @NotNull @JsonFormat(pattern="yyyy-MM-dd HH:mm:ss") private LocalDateTime planEnd;
    private String shift,requestKey;
    private Boolean overtimeApproved=false;
}
