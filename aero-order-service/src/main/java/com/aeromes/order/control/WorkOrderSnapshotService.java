package com.aeromes.order.control;

import com.aeromes.order.domain.*;
import com.aeromes.order.mapper.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Map;

/** 保存编制时的受控版本和 BOM，零件升版不改变已有工单的用量。 */
@Service
@RequiredArgsConstructor
public class WorkOrderSnapshotService {
    private final WorkOrderSnapshotMapper snapshotMapper;
    private final BomItemMapper bomMapper;
    private final ObjectMapper json;

    public void capture(String woNo, Part part, CraftRoute route) {
        try {
            snapshotMapper.save(woNo, part.getVersionNo(), route.getVersionNo(),
                    json.writeValueAsString(currentBom(part.getPartNo())));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    public List<BomItem> getBom(WorkOrder order) {
        String payload = snapshotMapper.bomPayload(order.getWoNo());
        // 历史种子工单没有编制快照，保留可查询性，新建工单始终有快照。
        if (payload == null) return currentBom(order.getPartNo());
        try { return json.readValue(payload, new TypeReference<List<BomItem>>() {}); }
        catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    public Map<String, Object> versions(String woNo) { return snapshotMapper.versions(woNo); }

    private List<BomItem> currentBom(String partNo) {
        return bomMapper.selectList(new LambdaQueryWrapper<BomItem>().eq(BomItem::getPartNo, partNo).orderByAsc(BomItem::getMaterialCode));
    }
}
