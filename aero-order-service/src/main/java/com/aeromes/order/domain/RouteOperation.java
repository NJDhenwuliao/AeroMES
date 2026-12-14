package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("route_operation")
public class RouteOperation {
    @TableId private Long id;
    private String routeCode;
    private Integer opSeq;
    private String opCode;
    private String opName;
    private String workCenter;
    private String equipmentType;
    private String mainEquipment;
    private String mainTooling;
    private BigDecimal stdHours;
    private String hourUnit;
    private String inspectMethod;
    private Boolean keyOp;
    private Boolean tempRecord;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;

    /** 实验一 UC04 的四类工序；兼容种子数据中的细分工序代码和中文名称。 */
    public String productionStage() {
        String code = java.util.Objects.toString(opCode, "").toUpperCase(java.util.Locale.ROOT);
        String name = java.util.Objects.toString(opName, "");
        if (java.util.Set.of("OP-CUT", "OP-RAW").contains(code) || name.contains("下料")) return "下料";
        if (java.util.Set.of("OP-HTR", "OP-ANN").contains(code) || name.matches(".*(热处理|退火|淬火|回火|时效).*")) return "热处理";
        if (java.util.Set.of("OP-INS", "OP-CHK", "OP-QC").contains(code) || name.matches(".*(检验|终检|检测).*")) return "检验";
        if (java.util.Set.of("OP-MIL", "OP-FIN", "OP-LTH", "OP-EDM", "OP-GRD", "OP-BRC", "OP-MACH").contains(code)
                || name.matches(".*(加工|铣|车削|钻|镗|磨削|拉削|电火花).*")) return "加工";
        return "辅助";
    }

    /** UML：校验顺序。工序编号严格递增。 */
    public void validateSequence(int previous) {
        if (opSeq == null || opSeq <= previous) throw new com.aeromes.common.exception.BizException(
                com.aeromes.common.exception.ErrorCode.BIZ_RULE_BLOCKED, "工序编号必须严格递增");
    }

    /** UML：调整参数。 */
    public void adjustParameters(BigDecimal hours, String type) {
        if (hours == null || hours.signum() <= 0 || type == null || type.isBlank()) {
            throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.PARAM_INVALID, "标准工时和设备类型无效");
        }
        stdHours = hours;
        equipmentType = type;
    }
}
