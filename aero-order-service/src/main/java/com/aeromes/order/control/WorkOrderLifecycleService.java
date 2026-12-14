package com.aeromes.order.control;
import com.aeromes.order.domain.*;
import com.aeromes.order.mapper.*;
import static com.aeromes.common.util.Rules.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
@Service @RequiredArgsConstructor public class WorkOrderLifecycleService {
    private final WorkOrderMapper orders;private final JdbcTemplate jdbc;
    @Transactional public void change(String no,String action,String reason) {
        WorkOrder order=orders.lockByWoNo(no);require(order!=null,"工单不存在");scope(order.getWorkshop());String before=order.getStatus();
        switch(action){case "hold"->{text(reason,"暂停原因");order.hold();order.setRemark(reason);}case "resume"->{require("暂停".equals(order.getStatus()),"仅暂停工单可恢复");order.setStatus("投产中");}case "close"->order.close();default->throw new IllegalArgumentException("操作无效");}
        orders.updateById(order);jdbc.update("insert into operation_audit(business_key,action,operator,before_value,after_value) values(?,?,?,jsonb_build_object('status',cast(? as text)),jsonb_build_object('status',cast(? as text)))",no,action,com.aeromes.common.context.UserContext.getEmpName(),before,order.getStatus());
    }
}
