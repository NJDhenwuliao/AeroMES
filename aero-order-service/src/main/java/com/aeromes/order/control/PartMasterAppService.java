package com.aeromes.order.control;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.aeromes.common.exception.BizException;
import com.aeromes.common.exception.ErrorCode;
import com.aeromes.common.result.PageResult;
import com.aeromes.common.util.SeqGenerator;
import com.aeromes.order.domain.AuditRecord;
import com.aeromes.order.domain.BomItem;
import com.aeromes.order.domain.Part;
import com.aeromes.order.domain.PartCategory;
import com.aeromes.order.domain.PartDrawing;
import com.aeromes.order.mapper.AuditRecordMapper;
import com.aeromes.order.mapper.BomItemMapper;
import com.aeromes.order.mapper.CraftRouteMapper;
import com.aeromes.order.mapper.PartCategoryMapper;
import com.aeromes.order.mapper.PartDrawingMapper;
import com.aeromes.order.mapper.PartMapper;
import com.aeromes.order.mapper.PartRevisionMapper;
import com.aeromes.common.context.UserContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PartMasterAppService {
    private final PartMapper partMapper;
    private final PartCategoryMapper categoryMapper;
    private final PartDrawingMapper drawingMapper;
    private final AuditRecordMapper auditRecordMapper;
    private final BomItemMapper bomMapper;
    private final CraftRouteMapper craftRouteMapper;
    private final PartRevisionMapper revisionMapper;
    private final ObjectMapper objectMapper;
    private final SeqGenerator seqGenerator;
    private final org.springframework.data.redis.core.StringRedisTemplate categoryCache;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    private Part lockPart(String partNo) {
        Part part = partMapper.lockByPartNo(partNo);
        if (part == null) throw new BizException(ErrorCode.NOT_FOUND, "零件不存在：" + partNo);
        return part;
    }

    public PageResult<Part> queryPartPage(long page, long size, String keyword, String status, String categoryCode) {
        Page<Part> request = new Page<>(Math.max(1, page), Math.min(200, Math.max(1, size)));
        LambdaQueryWrapper<Part> query = new LambdaQueryWrapper<Part>().eq(Part::getDeleted, 0);
        if (StringUtils.hasText(keyword)) {
            query.and(w -> w.like(Part::getPartNo, keyword).or().like(Part::getPartName, keyword)
                    .or().like(Part::getDrawingNo, keyword).or().like(Part::getMaterial, keyword));
        }
        if (StringUtils.hasText(status)) query.eq(Part::getStatus, status);
        if (StringUtils.hasText(categoryCode)) query.eq(Part::getCategoryCode, categoryCode);
        query.orderByDesc(Part::getUpdatedAt).orderByAsc(Part::getPartNo);
        return PageResult.of(partMapper.selectPage(request, query));
    }

    public Part getPart(String partNo) {
        Part part = partMapper.selectOne(new LambdaQueryWrapper<Part>()
                .eq(Part::getPartNo, partNo).eq(Part::getDeleted, 0));
        if (part == null) throw new BizException(ErrorCode.NOT_FOUND, "零件不存在：" + partNo);
        return part;
    }

    @Transactional
    public Part createPart(Part part) {
        validateRequiredFields(part);
        validatePartCodeUnique(part.getDrawingNo(), null);
        if (part.getQuotaKg() == null || part.getNetWeightKg() == null
                || part.getNetWeightKg().signum() < 0 || part.getQuotaKg().signum() <= 0 || part.getQuotaKg().compareTo(part.getNetWeightKg()) <= 0) {
            throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "材料定额必须大于零件净重");
        }
        if (part.getCategoryCode() != null && categoryMapper.selectCount(new LambdaQueryWrapper<PartCategory>()
                .eq(PartCategory::getCategoryCode, part.getCategoryCode()).eq(PartCategory::getDeleted, 0)) == 0) {
            throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "零件分类不存在");
        }
        do { part.setPartNo(seqGenerator.next("PRT")); }
        while (partMapper.selectCount(new LambdaQueryWrapper<Part>().eq(Part::getPartNo, part.getPartNo())) > 0);
        part.setVersionNo(StringUtils.hasText(part.getVersionNo()) ? part.getVersionNo() : "A.1");
        part.setStatus("草稿");
        part.setCreatedBy(UserContext.getEmpName());
        partMapper.insert(part);
        PartDrawing drawing = new PartDrawing();
        drawing.setDrawingCode(part.getDrawingNo());
        drawing.setPartId(part.getId());
        drawing.setProjectName(part.getAircraftType());
        drawing.setEffectiveDate(part.getEffectiveDate());
        drawingMapper.insert(drawing);
        return part;
    }

    @Transactional
    public void updatePart(String partNo, Part changes, boolean revise) {
        Part current = lockPart(partNo);
        if ("待审核".equals(current.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "审核中零件请先退回补正");
        if ("已冻结".equals(current.getStatus()) || "已作废".equals(current.getStatus())) {
            throw new BizException(ErrorCode.STATE_ILLEGAL, "冻结或作废的零件不可修改");
        }
        if (StringUtils.hasText(changes.getDrawingNo()) && !Objects.equals(current.getDrawingNo(), changes.getDrawingNo())) {
            validatePartCodeUnique(changes.getDrawingNo(), current.getId());
        }
        if (changes.getQuotaKg() != null && changes.getNetWeightKg() != null
                && changes.getQuotaKg().compareTo(changes.getNetWeightKg()) <= 0) {
            throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "材料定额必须大于零件净重");
        }
        if ("已发布".equals(current.getStatus())) {
            if (!revise) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "已发布零件只能通过版本升版修改");
            try { revisionMapper.archive(current.getId(), current.getVersionNo(), objectMapper.writeValueAsString(Map.of("part", current, "bom", listBom(partNo)))); }
            catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException("历史版本归档失败", ex); }
            current.setVersionNo(nextVersion(current.getVersionNo()));
            current.setStatus("草稿");
        }
        mergeChanges(current, changes);
        validateRequiredFields(current);
        if (categoryMapper.selectCount(new LambdaQueryWrapper<PartCategory>().eq(PartCategory::getCategoryCode, current.getCategoryCode())) == 0) throw new BizException(ErrorCode.PARAM_INVALID, "零件分类不存在");
        if (current.getNetWeightKg().signum() < 0 || current.getQuotaKg().compareTo(current.getNetWeightKg()) <= 0) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "材料定额必须大于非负净重");
        current.setUpdatedBy(UserContext.getEmpName());
        partMapper.updateById(current);
        PartDrawing drawing = drawingMapper.selectOne(new LambdaQueryWrapper<PartDrawing>()
                .eq(PartDrawing::getPartId, current.getId()).eq(PartDrawing::getDeleted, 0));
        if (drawing != null) {
            drawing.setDrawingCode(current.getDrawingNo());
            drawing.setProjectName(current.getAircraftType());
            drawing.setEffectiveDate(current.getEffectiveDate());
            drawingMapper.updateById(drawing);
        }
    }

    public void validateRequiredFields(Part part) {
        if (part == null || !StringUtils.hasText(part.getPartName()) || !StringUtils.hasText(part.getDrawingNo())
                || !StringUtils.hasText(part.getMaterial()) || part.getQuotaKg() == null || part.getNetWeightKg() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "零件名称、图号、材质、材料定额和净重为必填项");
        }
    }

    public void validatePartCodeUnique(String drawingNo, Long excludeId) {
        LambdaQueryWrapper<Part> query = new LambdaQueryWrapper<Part>().eq(Part::getDrawingNo, drawingNo)
                .eq(Part::getDeleted, 0);
        if (excludeId != null) query.ne(Part::getId, excludeId);
        PartDrawing drawing = new PartDrawing();
        drawing.setDrawingCode(drawingNo);
        drawing.validateUniqueness(partMapper.selectCount(query) > 0);
    }

    @Transactional
    public void submitPartAudit(String partNo) {
        Part part = lockPart(partNo);
        part.submitAudit();
        partMapper.updateById(part);
        AuditRecord record = new AuditRecord();
        record.setPartId(part.getId());
        record.recordConclusion(UserContext.getEmpName(), "待审核", "提交审核");
        auditRecordMapper.insert(record);
    }

    @Transactional
    public void publishPart(String partNo) {
        Part part = lockPart(partNo);
        if (listBom(partNo).isEmpty()) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "发布前必须维护 BOM");
        if (part.getQuotaKg() == null || part.getNetWeightKg() == null || part.getQuotaKg().compareTo(part.getNetWeightKg()) <= 0) {
            throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "材料定额必须大于零件净重");
        }
        if (!StringUtils.hasText(part.getRouteCode()) || craftRouteMapper.selectCount(
                new LambdaQueryWrapper<com.aeromes.order.domain.CraftRoute>()
                        .eq(com.aeromes.order.domain.CraftRoute::getRouteCode, part.getRouteCode())
                        .eq(com.aeromes.order.domain.CraftRoute::getStatus, "已生效")
                        .eq(com.aeromes.order.domain.CraftRoute::getDeleted, 0)) == 0) {
            throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "发布零件前必须维护默认工艺路线");
        }
        part.publish();
        part.setEffectiveDate(LocalDate.now());
        partMapper.updateById(part);
        PartDrawing drawing = drawingMapper.selectOne(new LambdaQueryWrapper<PartDrawing>().eq(PartDrawing::getPartId, part.getId()));
        if (drawing != null) { drawing.setEffectiveDate(part.getEffectiveDate()); drawingMapper.updateById(drawing); }
        AuditRecord record = new AuditRecord();
        record.setPartId(part.getId());
        record.recordConclusion(UserContext.getEmpName(), "通过", "发布");
        auditRecordMapper.insert(record);
    }

    @Transactional
    public void freezePart(String partNo, String reason) {
        if (!StringUtils.hasText(reason)) throw new BizException(ErrorCode.PARAM_INVALID, "冻结原因不能为空");
        Part part = lockPart(partNo);
        part.freeze();
        part.setFrozenReason(reason);
        partMapper.updateById(part);
    }

    public List<PartCategory> listPartCategory() {
        String key = "aero:order:part-category:v1";
        String cached = categoryCache.opsForValue().get(key);
        if (cached != null) {
            try { return objectMapper.readValue(cached, new com.fasterxml.jackson.core.type.TypeReference<List<PartCategory>>() {}); }
            catch (com.fasterxml.jackson.core.JsonProcessingException ex) { categoryCache.delete(key); }
        }
        List<PartCategory> categories = categoryMapper.selectList(new LambdaQueryWrapper<PartCategory>()
                .eq(PartCategory::getDeleted, 0).orderByAsc(PartCategory::getSortNo));
        try { categoryCache.opsForValue().set(key, objectMapper.writeValueAsString(categories), java.time.Duration.ofMinutes(10)); }
        catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
        return categories;
    }

    public List<Map<String, Object>> listPartCategoryTree() {
        List<PartCategory> categories = listPartCategory();
        List<Part> parts = partMapper.selectList(new LambdaQueryWrapper<Part>().eq(Part::getDeleted, 0));
        Map<Long, Map<String, Object>> nodes = new LinkedHashMap<>();
        for (PartCategory category : categories) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("categoryCode", category.getCategoryCode());
            node.put("categoryName", category.getCategoryName());
            node.put("parentId", category.getParentId());
            node.put("partCount", parts.stream().filter(p -> Objects.equals(category.getCategoryCode(), p.getCategoryCode())).count());
            node.put("children", new ArrayList<Map<String, Object>>());
            nodes.put(category.getId(), node);
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (PartCategory category : categories) {
            Map<String, Object> node = nodes.get(category.getId());
            if (category.getParentId() != null && nodes.containsKey(category.getParentId())) {
                @SuppressWarnings("unchecked") List<Map<String, Object>> children = (List<Map<String, Object>>) nodes.get(category.getParentId()).get("children");
                children.add(node);
            } else roots.add(node);
        }
        return roots;
    }

    public List<AuditRecord> listAuditRecord(String partNo) {
        Part part = getPart(partNo);
        return auditRecordMapper.selectList(new LambdaQueryWrapper<AuditRecord>()
                .eq(AuditRecord::getPartId, part.getId()).eq(AuditRecord::getDeleted, 0)
                .orderByDesc(AuditRecord::getAuditTime));
    }

    public List<Map<String, Object>> listRevision(String partNo) { return revisionMapper.history(getPart(partNo).getId()); }

    @Transactional
    public void saveBom(String partNo, com.aeromes.order.dto.BomSaveRequest request) {
        Part part = lockPart(partNo);
        if (!"草稿".equals(part.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅草稿零件可以维护 BOM；已发布零件请先升版");
        java.util.Set<String> codes = new java.util.HashSet<>();
        for (var line : request.getLines()) {
            if (!codes.add(line.getMaterialCode())) throw new BizException(ErrorCode.CONFLICT, "BOM 物料重复：" + line.getMaterialCode());
        }
        bomMapper.deleteForPart(partNo);
        for (var line : request.getLines()) {
            BomItem item = line.toEntity();
            item.setPartNo(partNo);
            bomMapper.insert(item);
        }
    }

    @Transactional
    public void rejectPart(String partNo, String reason) {
        if (!StringUtils.hasText(reason)) throw new BizException(ErrorCode.PARAM_INVALID, "退回原因不能为空");
        Part part = lockPart(partNo);
        if (!"待审核".equals(part.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅待审核零件可退回");
        part.setStatus("草稿");
        partMapper.updateById(part);
        AuditRecord record = new AuditRecord();
        record.setPartId(part.getId());
        record.recordConclusion(UserContext.getEmpName(), "驳回", reason);
        auditRecordMapper.insert(record);
    }

    @Transactional
    public void changeLifecycle(String partNo, String action) {
        Part part = lockPart(partNo);
        if ("unfreeze".equals(action)) {
            if (!"已冻结".equals(part.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅冻结零件可以解冻");
            part.setStatus("已发布");
        } else {
            Integer active=jdbc.queryForObject("select count(*) from work_order where part_no=? and status not in ('已关闭','已取消') and deleted=0",Integer.class,partNo);
            if(active>0)throw new BizException(ErrorCode.BIZ_RULE_BLOCKED,"存在未关闭工单，不能作废零件");
            part.voidPart();
        }
        partMapper.updateById(part);
        AuditRecord record=new AuditRecord();record.setPartId(part.getId());record.recordConclusion(UserContext.getEmpName(),"unfreeze".equals(action)?"解冻":"作废","主数据生命周期操作");auditRecordMapper.insert(record);
    }

    public List<BomItem> listBom(String partNo) {
        getPart(partNo);
        return bomMapper.selectList(new LambdaQueryWrapper<BomItem>().eq(BomItem::getPartNo, partNo)
                .eq(BomItem::getDeleted, 0).orderByAsc(BomItem::getMaterialCode));
    }

    private void mergeChanges(Part target, Part source) {
        if (StringUtils.hasText(source.getPartName())) target.setPartName(source.getPartName());
        if (StringUtils.hasText(source.getCategoryCode())) target.setCategoryCode(source.getCategoryCode());
        if (StringUtils.hasText(source.getDrawingNo())) target.setDrawingNo(source.getDrawingNo());
        if (StringUtils.hasText(source.getMaterial())) target.setMaterial(source.getMaterial());
        if (StringUtils.hasText(source.getBlankSpec())) target.setBlankSpec(source.getBlankSpec());
        if (source.getQuotaKg() != null) target.setQuotaKg(source.getQuotaKg());
        if (source.getNetWeightKg() != null) target.setNetWeightKg(source.getNetWeightKg());
        if (source.getLossRate() != null) target.setLossRate(source.getLossRate());
        if (StringUtils.hasText(source.getCraftType())) target.setCraftType(source.getCraftType());
        if (StringUtils.hasText(source.getAircraftType())) target.setAircraftType(source.getAircraftType());
        if (StringUtils.hasText(source.getRouteCode())) target.setRouteCode(source.getRouteCode());
    }

    private String nextVersion(String version) {
        if (!StringUtils.hasText(version)) return "A.1";
        int separator = version.lastIndexOf('.');
        if (separator < 0) return version + ".1";
        try { return version.substring(0, separator + 1) + (Integer.parseInt(version.substring(separator + 1)) + 1); }
        catch (NumberFormatException ex) { return version + ".1"; }
    }
}
