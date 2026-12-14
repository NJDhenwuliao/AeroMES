package com.aeromes.api.dto;
import lombok.Data;
@Data public class AssignmentDTO {
    private Long assignmentId;
    private String woNo,empNo,empName;
    private Integer opSeq,assignQty;
    private Boolean cancelled;
}
