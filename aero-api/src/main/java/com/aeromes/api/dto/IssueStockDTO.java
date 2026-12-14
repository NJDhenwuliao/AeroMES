package com.aeromes.api.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/** 发料请求 —— 对应 UML「领料单」控制类发料操作的参数对象 */
@Data
public class IssueStockDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String issueNo;
    private String woNo;
    private Integer opSeq;
    private String warehouseCode;
    private String operator;

    private List<Line> lines;

    @Data
    public static class Line implements Serializable {

        private static final long serialVersionUID = 1L;

        private Integer lineNo;
        private String materialCode;
        /** 本次交付后的累计实发量；重复相同目标不会重复扣库。 */
        private BigDecimal issuedQty;
    }
}
