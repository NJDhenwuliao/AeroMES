package com.aeromes.api.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/** 库存校验行 —— 对应 UML「领料明细」的可发/触预警/超库存判定 */
@Data
public class StockCheckDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Integer lineNo;
    private String materialCode;
    private String materialName;
    private String warehouseCode;

    /** 本次需求数量 */
    private BigDecimal demandQty;

    /** 申请数量 */
    private BigDecimal applyQty;

    /** 当前可用余量 */
    private BigDecimal availableQty;

    /** 安全库存 */
    private BigDecimal safetyStock;

    /** 校验结果：可发 / 触预警 / 超库存 */
    private String checkResult;
}
