package com.aeromes.order.control;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.aeromes.common.exception.BizException;
import com.aeromes.common.exception.ErrorCode;
import com.aeromes.common.result.PageResult;
import com.aeromes.common.util.SeqGenerator;
import com.aeromes.order.domain.CraftRoute;
import com.aeromes.order.domain.RouteOperation;
import com.aeromes.order.mapper.CraftRouteMapper;
import com.aeromes.order.mapper.RouteOperationMapper;
import com.aeromes.order.mapper.EquipmentResourceMapper;
import com.aeromes.order.mapper.CraftQualificationMapper;
import com.aeromes.order.mapper.PartCategoryMapper;
import com.aeromes.order.domain.*;
import com.aeromes.common.context.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class RouteAppService {
    private final CraftRouteMapper routeMapper;
    private final RouteOperationMapper operationMapper;
    private final SeqGenerator seqGenerator;
    private final EquipmentResourceMapper equipmentMapper;
    private final CraftQualificationMapper qualificationMapper;
    private final PartCategoryMapper categoryMapper;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper json;

    private CraftRoute lockRoute(String routeCode) {
        CraftRoute route = routeMapper.lockByCode(routeCode);
        if (route == null) throw new BizException(ErrorCode.NOT_FOUND, "工艺路线不存在");
        return route;
    }

    public PageResult<CraftRoute> page(long page, long size, String keyword, String status) {
        Page<CraftRoute> request = new Page<>(Math.max(1, page), Math.min(200, Math.max(1, size)));
        LambdaQueryWrapper<CraftRoute> query = new LambdaQueryWrapper<CraftRoute>().eq(CraftRoute::getDeleted, 0);
        if (StringUtils.hasText(keyword)) query.and(w -> w.like(CraftRoute::getRouteCode, keyword).or().like(CraftRoute::getRouteName, keyword));
        if (StringUtils.hasText(status)) query.eq(CraftRoute::getStatus, status);
        query.orderByDesc(CraftRoute::getCreatedAt).orderByAsc(CraftRoute::getRouteCode);
        return PageResult.of(routeMapper.selectPage(request, query));
    }

    public CraftRoute get(String routeCode) {
        CraftRoute route = routeMapper.selectOne(new LambdaQueryWrapper<CraftRoute>()
                .eq(CraftRoute::getRouteCode, routeCode).eq(CraftRoute::getDeleted, 0));
        if (route == null) throw new BizException(ErrorCode.NOT_FOUND, "工艺路线不存在：" + routeCode);
        return route;
    }

    @Transactional
    public CraftRoute createRoute(CraftRoute route) {
        if (!StringUtils.hasText(route.getRouteName()) || !StringUtils.hasText(route.getPartCategoryCode())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "路线名称和适用零件分类为必填项");
        }
        if (categoryMapper.selectCount(new LambdaQueryWrapper<PartCategory>().eq(PartCategory::getCategoryCode, route.getPartCategoryCode())) == 0) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "适用零件分类不存在");
        if (!StringUtils.hasText(route.getRouteCode())) {
            do { route.setRouteCode(seqGenerator.next("RTE")); }
            while (routeMapper.selectCount(new LambdaQueryWrapper<CraftRoute>().eq(CraftRoute::getRouteCode, route.getRouteCode())) > 0);
        }
        if (routeMapper.selectCount(new LambdaQueryWrapper<CraftRoute>().eq(CraftRoute::getRouteCode, route.getRouteCode())) > 0) {
            throw new BizException(ErrorCode.CONFLICT, "路线编码已存在：" + route.getRouteCode());
        }
        route.setVersionNo(StringUtils.hasText(route.getVersionNo()) ? route.getVersionNo() : "V1.0");
        route.setStatus("拟制");
        route.setId(null);
        route.setPreparedBy(UserContext.getEmpName());
        routeMapper.insert(route);
        return route;
    }

    @Transactional
    public CraftRoute updateRoute(CraftRoute changes) {
        CraftRoute route = lockRoute(changes.getRouteCode());
        if (!"拟制".equals(route.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅拟制状态路线可以修改");
        if (StringUtils.hasText(changes.getRouteName())) route.setRouteName(changes.getRouteName());
        if (StringUtils.hasText(changes.getPartCategoryCode())) {
            if (categoryMapper.selectCount(new LambdaQueryWrapper<PartCategory>().eq(PartCategory::getCategoryCode, changes.getPartCategoryCode())) == 0) {
                throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "适用零件分类不存在");
            }
            route.setPartCategoryCode(changes.getPartCategoryCode());
        }
        if (StringUtils.hasText(changes.getPartNo())) route.setPartNo(changes.getPartNo());
        if (StringUtils.hasText(changes.getVersionNo())) route.setVersionNo(changes.getVersionNo());
        routeMapper.updateById(route);
        return route;
    }

    @Transactional
    public void addRouteOperation(String routeCode, RouteOperation operation) {
        CraftRoute route = lockRoute(routeCode);
        if (!"拟制".equals(route.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅拟制状态路线可以维护工序");
        if (operation.getOpSeq() == null || operation.getOpSeq() <= 0 || !StringUtils.hasText(operation.getOpName())
                || !StringUtils.hasText(operation.getWorkCenter()) || operation.getStdHours() == null
                || operation.getStdHours().signum() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "工序号、工序名称、工作中心及正数标准工时为必填项");
        }
        if (operationMapper.selectCount(new LambdaQueryWrapper<RouteOperation>()
                .eq(RouteOperation::getRouteCode, routeCode).eq(RouteOperation::getOpSeq, operation.getOpSeq())) > 0) {
            throw new BizException(ErrorCode.CONFLICT, "路线内工序号重复：" + operation.getOpSeq());
        }
        if (operation.getOpSeq() % 10 != 0) throw new BizException(ErrorCode.PARAM_INVALID, "工序号必须为 10 的正整数倍");
        if (listRouteOperation(routeCode).size() >= 50) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "每条路线最多 50 道工序");
        operation.setId(null);
        operation.setRouteCode(routeCode);
        operationMapper.insert(operation);
    }

    public void validateOperationSequence(String routeCode) {
        List<RouteOperation> operations = listRouteOperation(routeCode);
        if (operations.isEmpty() || operations.size() > 50) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "工艺路线应包含 1 至 50 道工序");
        int previous = 0;
        List<String> requiredStages = List.of("下料", "加工", "热处理", "检验");
        int nextStage = 0;
        for (RouteOperation operation : operations) {
            if (operation.getOpSeq() == null || operation.getOpSeq() <= previous || operation.getOpSeq() % 10 != 0
                    || operation.getStdHours() == null || operation.getStdHours().signum() <= 0) {
                throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "工序顺序或标准工时无效");
            }
            if (!List.of("h/件", "h/炉", "h/批").contains(java.util.Objects.toString(operation.getHourUnit(), ""))) {
                throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "标准工时单位须为 h/件、h/炉或 h/批");
            }
            String inspection = java.util.Objects.toString(operation.getInspectMethod(), "");
            if (Boolean.TRUE.equals(operation.getKeyOp()) && !inspection.contains("专检") && !inspection.contains("首件")) {
                throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "关键工序须配置专检或首件鉴定方式：" + operation.getOpName());
            }
            if (nextStage < requiredStages.size() && requiredStages.get(nextStage).equals(operation.productionStage())) nextStage++;
            operation.validateSequence(previous);
            previous = operation.getOpSeq();
        }
        if (nextStage < requiredStages.size()) {
            throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "路线须按顺序包含下料→加工→热处理→检验四类工序，请补齐或调整工序");
        }
    }

    @Transactional
    public void submitRoute(String routeCode) {
        CraftRoute route = lockRoute(routeCode);
        validateOperationSequence(routeCode);
        route.submitApproval();
        routeMapper.updateById(route);
    }

    @Transactional
    public void publishRoute(String routeCode) {
        CraftRoute route = lockRoute(routeCode);
        validateOperationSequence(routeCode);
        validateEquipmentCapability(routeCode);
        route.publish();
        route.setEffectiveDate(LocalDate.now());
        route.setApprovedBy(UserContext.getEmpName());
        routeMapper.updateById(route);
        CraftQualification qualification = new CraftQualification();
        qualification.setRouteCode(routeCode);
        qualification.recordEvaluation(UserContext.getEmpName(), "通过");
        qualificationMapper.insert(qualification);
    }

    /** 对应 UML：U4 工艺路线控制器.校验设备能力()。 */
    public void validateEquipmentCapability(String routeCode) {
        for (RouteOperation operation : listRouteOperation(routeCode)) {
            if (!StringUtils.hasText(operation.getEquipmentType()) || equipmentMapper.selectList(new LambdaQueryWrapper<EquipmentResource>()
                    .eq(EquipmentResource::getEquipmentType, operation.getEquipmentType())).stream()
                    .noneMatch(resource -> resource.queryAvailableCapacity().signum() > 0)) {
                throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "工序无可用设备产能：" + operation.getOpName());
            }
        }
    }

    public List<EquipmentResource> listEquipmentResource() { return equipmentMapper.selectList(new LambdaQueryWrapper<EquipmentResource>().orderByAsc(EquipmentResource::getEquipmentCode)); }

    @Transactional
    public void disableRoute(String routeCode) {
        CraftRoute route = lockRoute(routeCode);
        route.disable();
        routeMapper.updateById(route);
    }

    public List<RouteOperation> listRouteOperation(String routeCode) {
        get(routeCode);
        return operationMapper.selectList(new LambdaQueryWrapper<RouteOperation>()
                .eq(RouteOperation::getRouteCode, routeCode).eq(RouteOperation::getDeleted, 0)
                .orderByAsc(RouteOperation::getOpSeq));
    }

    @Transactional
    public void adjustOperation(String routeCode, int opSeq, RouteOperation changes) {
        CraftRoute route = lockRoute(routeCode);
        if (!"拟制".equals(route.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅拟制路线可以调整工序参数");
        RouteOperation operation = operationMapper.selectOne(new LambdaQueryWrapper<RouteOperation>()
                .eq(RouteOperation::getRouteCode, routeCode).eq(RouteOperation::getOpSeq, opSeq));
        if (operation == null) throw new BizException(ErrorCode.NOT_FOUND, "工序不存在");
        if (changes.getOpSeq() != opSeq) throw new BizException(ErrorCode.PARAM_INVALID, "工序号不可修改");
        changes.setId(operation.getId());
        changes.adjustParameters(changes.getStdHours(), changes.getEquipmentType());
        changes.setRouteCode(routeCode);
        changes.setDeleted(0);
        operationMapper.updateById(changes);
    }

    @Transactional
    public void rejectRoute(String code) {
        CraftRoute route = lockRoute(code);
        if (!"待审批".equals(route.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅待审批路线可退回");
        route.setStatus("拟制");
        routeMapper.updateById(route);
    }

    @Transactional
    public void discardRoute(String code) {
        CraftRoute route = lockRoute(code);
        route.discard();
        routeMapper.updateById(route);
    }

    @Transactional
    public void reopenRoute(String code) {
        CraftRoute route = lockRoute(code);
        if (!"已停用".equals(route.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅停用路线可以启封");
        validateOperationSequence(code);
        validateEquipmentCapability(code);
        route.setStatus("已生效");
        routeMapper.updateById(route);
    }
    @Transactional
    public CraftRoute reviseRoute(String code,String version,String reason) {
        CraftRoute route=lockRoute(code);
        com.aeromes.common.util.Rules.require(List.of("已生效","已停用").contains(route.getStatus()),"仅生效或停用路线可修订");
        com.aeromes.common.util.Rules.text(version,"新版本号");com.aeromes.common.util.Rules.text(reason,"修订原因");
        com.aeromes.common.util.Rules.require(version.length()<=20&&reason.length()<=300&&!version.equals(route.getVersionNo()),"版本号须与当前版本不同，最多20字；原因最多300字");
        Integer used=jdbc.queryForObject("select count(*) from route_revision where route_code=? and version_no=?",Integer.class,code,version);
        com.aeromes.common.util.Rules.require(used==0,"新版本号已存在历史归档中");
        try {
            String snapshot=json.writeValueAsString(java.util.Map.of("route",route,"operations",listRouteOperation(code),"reason",reason,"operator",UserContext.getEmpName()));
            jdbc.update("insert into route_revision(route_code,version_no,payload) values(?,?,?::jsonb)",code,route.getVersionNo(),snapshot);
        }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException("路线归档失败",e);}
        route.setVersionNo(version);route.setStatus("拟制");route.setPreparedBy(UserContext.getEmpName());routeMapper.updateById(route);
        jdbc.update("update craft_route set effective_date=null,approved_by=null where id=?",route.getId());route.setEffectiveDate(null);route.setApprovedBy(null);
        return route;
    }
    public List<java.util.Map<String,Object>> revisions(String code) {
        get(code);return jdbc.queryForList("select id,version_no as \"versionNo\",payload::text as payload,created_at as \"createdAt\" from route_revision where route_code=? order by id desc",code);
    }
}
