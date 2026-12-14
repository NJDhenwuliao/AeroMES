package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("audit_record")
public class AuditRecord {
    @TableId(type = IdType.AUTO) private Long id;
    private Long partId;
    private String auditor;
    private String auditResult;
    private LocalDateTime auditTime;
    private String opinion;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;

    public void recordConclusion(String auditor, String conclusion, String opinion) {
        this.auditor = auditor;
        this.auditResult = conclusion;
        this.opinion = opinion;
        this.auditTime = LocalDateTime.now();
    }
}
