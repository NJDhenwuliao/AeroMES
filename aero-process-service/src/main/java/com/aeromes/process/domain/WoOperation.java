package com.aeromes.process.domain;
import com.aeromes.api.dto.WoOperationView;
import com.baomidou.mybatisplus.annotation.*;
import lombok.*;
import java.time.*;
import java.math.*;
import static com.aeromes.common.util.Rules.*;
@Data @EqualsAndHashCode(callSuper=true) @TableName("wo_operation")
public class WoOperation extends WoOperationView {
    @TableId(type=IdType.AUTO) private Long id;
    private String equipmentCode,toolingCode;
    private Integer deleted,inspectionQty,reworkPending;
    private LocalDateTime createdAt,updatedAt;
    public void start() { require("待开工".equals(getStatus()),"仅待开工工序可开工"); setStatus("加工中"); setStartTime(LocalDateTime.now()); }
    public void report(int qty,int ok,int ng,BigDecimal hours) {
        require("加工中".equals(getStatus()),"仅加工中工序可报工");
        require(qty>0 && ok>=0 && ng>=0 && (long)ok+ng==qty && (long)zero(getDoneQty())+qty<=getPlanQty(),"报工数量越界");
        setDoneQty(zero(getDoneQty())+qty); setOkQty(zero(getOkQty())+ok); setNgQty(zero(getNgQty())+ng);
        setActualHours(zero(getActualHours()).add(hours)); inspectionQty=zero(inspectionQty)+qty;
        if(getDoneQty().equals(getPlanQty())) setStatus("待检验");
    }
    public void transferToNext() { require("已完工".equals(getStatus()) && zero(getOkQty())>0,"工序未检验合格，不能转下道"); setTransferred(true); }
    public BigDecimal queryStdHours() { return getStdHours()==null?getPlanHours():getStdHours(); }
}
