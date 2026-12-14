package com.aeromes.api.dto;

import lombok.Data;

import java.io.Serializable;

/** 工序完工通知 —— process 服务在报工完工后回调 material / board */
@Data
public class OperationDoneDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String woNo;
    private Integer opSeq;
    private String opCode;
    private Integer doneQty;
    private Integer okQty;
    private Integer ngQty;
    private String operator;
    private String finishTime;
}
