package com.aeromes.process.control;
import com.aeromes.api.dto.WoOperationView;
import com.aeromes.api.feign.OrderFeign;
import com.aeromes.common.exception.*;
import com.aeromes.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

/** 第一阶段仅提供跨服务工序查询；报工、检验、流转命令在第二阶段实现。 */
@Service
@RequiredArgsConstructor
public class OperationQueryAppService {
    private final OrderFeign orderFeign;
    private final OperationReportAppService execution;
    public List<WoOperationView> listOperations(String woNo) {
        if(woNo!=null && !woNo.isBlank()) return new java.util.ArrayList<WoOperationView>(execution.listOperations(woNo));
        Result<List<WoOperationView>> result = orderFeign.listOperations(woNo);
        if (result == null || !result.isSuccess() || result.getData() == null) throw new BizException(ErrorCode.REMOTE_CALL_FAILED, "无法读取工单工序");
        return result.getData();
    }
}
