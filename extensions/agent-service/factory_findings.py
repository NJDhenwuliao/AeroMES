"""Render evidence-backed facts without asking the model to invent an answer."""
from decimal import Decimal, InvalidOperation


def positive(value):
    decimal = number(value)
    return decimal is not None and decimal > 0


def number(value):
    try:
        decimal = Decimal(str(value))
        return decimal if decimal.is_finite() else None
    except (InvalidOperation, ValueError):
        return None


def remaining_processing_hours(evidence):
    """Nominal machining effort. Excludes queueing, rework and resource calendars."""
    if evidence.get('truncated'):
        return None
    operations = records(evidence)
    if not operations:
        return None
    hours = Decimal(0)
    for operation in operations:
        if operation.get('status') in ('已完工','已终止'):
            continue
        planned = number(operation.get('planQty'))
        done = number(operation.get('doneQty'))
        if planned is None or done is None or not 0 <= done <= planned:
            return None
        remaining = planned - done
        if remaining == 0:
            continue
        standard = number(operation.get('stdHours'))
        unit = operation.get('hourUnit')
        if standard is None or standard <= 0 or unit not in ('h/件','h/批'):
            return None
        hours += standard * (remaining if unit == 'h/件' else 1)
    return hours


def summaries(evidence, groups):
    out = []
    data = {item['tool']:item for item in evidence if item['status']=='ok'}
    def add(tool, text, kind='fact', other=None):
        refs = [data[tool]['id']]
        if other: refs.append(data[other]['id'])
        out.append({'kind':kind,'text':text,'refs':refs})
    def rows(t):
        return data.get(t,{}).get('data',{}).get('records',[])
    def get(t):
        return data[t]['data']

    for item in evidence:
        if item['tool'] == 'order' and item['status'] == 'ok':
            row=item['data']
            text=f"{row['woNo']} 的状态为{row.get('status','未记录')}，成品进度 {row.get('doneQty','—')}/{row.get('planQty','—')} {row.get('unit') or '件'}，计划完工日 {row.get('planEndDate') or '未登记'}。"
            out.append({'kind':'fact','text':text,'refs':[item['id']]})
    if 'reports' in data:
        has_filtered = False
        for item in evidence:
            if item['tool'] != 'reports' or item['status'] != 'ok' or 'total' not in item['data']:
                continue
            has_filtered = True
            page = item['data']
            lines = [f"符合筛选条件的报工记录有 **{page['total']} 条**，当前是第 {page['page']} 页。"]
            if page.get('unknownShift'):
                lines.append(f"另有 {page['unknownShift']} 条记录的班次无法核实，未计入。")
            for row in records(page):
                lines.append(f"- {row.get('reporter') or '报工人未登记'} · {row.get('reportNo','—')} · 第 {row.get('opSeq','—')} 道工序 · {row.get('reportQty','—')} 件 · {row.get('status','—')}")
            out.append({'kind':'fact','text':'\n\n'.join(lines),
                        'refs':[item['id']]})
        active=[r for r in rows('reports') if r.get('revoked') is False]
        if active and not has_filtered:
            r=active[0]
            add('reports',f"可见的近期有效报工 {r.get('reportNo','—')} 已记录在第 {r.get('opSeq','—')} 道工序，本次报工 {r.get('reportQty','—')} 件。工序报工数与完工成品数是不同口径。")
        elif not has_filtered:
            add('reports','本次读取范围内未发现有效报工。历史结果不确定时，请核对原回执。','unknown')
    if 'terminal' in data:
        open_cases = [r for r in rows('terminal') if r.get('exceptionStatus') in ('OPEN','CLAIMED','IN_PROGRESS','VERIFYING') or r.get('uncertain')]
        if open_cases:
            r=open_cases[0]
            add('terminal',f"第 {r.get('opSeq','—')} 道工序有待核对的终端记录，提交状态 {r.get('status','—')}。先在异常中心核对原请求。")
        elif rows('terminal'):
            add('terminal','已读取近期终端记录，可分别核对生产提交、工时联动及进度投影。')
    if 'operations' in data:
        active = {r['opSeq']:r for r in rows('operations') if 'opSeq' in r}
        held = [str(seq) for seq,r in active.items() if '挂起' in (r.get('status') or '')]
        if held: add('operations','工序 '+ '、'.join(held)+' 当前处于挂起状态。')
        if 'progress' in data:
            old={r['opSeq']:r for r in rows('progress') if 'opSeq' in r}
            behind=[str(seq) for seq,r in active.items() if isinstance(r.get('revision'),int)
                    and isinstance(old.get(seq,{}).get('revision'),int) and r['revision']>old[seq]['revision']]
            if behind:
                add('operations','工序 '+ '、'.join(behind)+' 的执行版本大于读取到的进度投影版本，观察到版本差。刷新后可再次核对。','inference','progress')
            elif not held:
                add('progress','本次没有从两份记录证实工序投影落后。还可核对看板的统计期间与原报工回执。','unknown','operations')
        elif active and not held:
            r=next(iter(active.values()))
            add('operations',f"已读取工序状态，工序 {r['opSeq']}（{r.get('opName','—')}）为{r.get('status','—')}。")
    if 'feeding' in data:
        missing=[r for r in rows('feeding') if positive(r.get('remainingQty'))]
        if missing:
            text='、'.join(f"{r['materialCode']} {r['remainingQty']}" for r in missing[:4])
            add('feeding',f"课程领料账中仍有未领足的材料，物料与未领数量为 {text}。")
        else:
            add('feeding','已读取的课程领料行未发现剩余需求。请以工序开工校验为准。' if rows('feeding')
                else '本次未取得课程领料明细，无法据此判断课程开工用料。','fact' if rows('feeding') else 'unknown')
    for tool in ('supply_risk','portfolio'):
        if tool not in data: continue
        if rows(tool):
            r=rows(tool)[0]
            add(tool,f"扩展仓 {r.get('warehouseCode','—')} 的 {r.get('materialCode','—')} 供料风险涉及工单 {r.get('woNo','—')}。该单未覆盖 {r.get('uncoveredQty','—')} {r.get('unit','')}，同仓同物料池缺口 {r.get('poolGapQty','—')} {r.get('unit','')}。待到货量独立列在证据中。")
        else:
            add(tool,'当前可读范围内没有查到已批准且仍未覆盖的扩展需求。')
    if 'lot' in data:
        lot=get('lot')
        add('lot',f"扩展仓 {lot.get('warehouseCode','—')} 的 {lot.get('supplierLot','—')} 当前{'已冻结' if lot.get('frozen') else '未标记冻结'}。有效期 {lot.get('expiresOn') or '未登记'}。")
        def order_names(section):
            return '、'.join(dict.fromkeys(r['woNo'] for r in records(lot.get(section)) if 'woNo' in r
                          and (section!='reservations' or positive(r.get('remainingQty')))))
        issued=order_names('issues')
        remaining=order_names('reservations')
        if issued or remaining:
            add('lot',f"已发料去向包括 {issued or '当前可见明细为空'}。仍有未发预留的工单包括 {remaining or '当前可见明细为空'}。")
    if 'lot_impact' in data:
        impact = get('lot_impact')
        states = {'STARTED':'已开工', 'NOT_STARTED':'未开工', 'UNKNOWN':'待核实'}
        heading = (f"在当前授权范围内，批次 {impact['supplierLot']} 关联 **{impact['total']} 张工单**。"
                   f"其中已开工 {impact['started']} 张、未开工 {impact['notStarted']} 张、待核实 {impact['unknown']} 张。")
        details = [f"- {r['woNo']} · {states[r['startState']]}" for r in records(impact)]
        add('lot_impact', heading + ('\n\n' + '\n'.join(details) if details else ''))
    for item in evidence:
        if item['tool'] != 'sync_check' or item['status'] != 'ok':
            continue
        row = item['data']
        execution, projection = row.get('executionRevision'), row.get('projectionRevision')
        match = row.get('terminal', {}).get('progressState')
        state = {'OBSERVED':'已观察到同步','WAITING':'等待核对','UNKNOWN':'尚未确认',
                 'MISMATCH':'记录不一致','PENDING':'待同步'}.get(match,match)
        versions = f"执行版本 {execution}、看板投影版本 {projection}。" if isinstance(execution, int) and isinstance(projection, int) else "当前证据不足，无法比对两个版本。"
        text = f"再次核对第 {row['opSeq']} 道工序，{versions}" + (f"最近一笔终端提交的进度联动状态为 {state}。" if state else "没有查到该工序的终端联动记录。")
        out.append({'kind':'fact','text':text,'refs':[item['id']]})
    if 'order_lots' in data and rows('order_lots') and 'lot' not in data:
        add('order_lots','已查到关联批次。可从证据表选择批次追查冻结及发料去向。')
    resource_rows = [item for item in evidence if item['tool']=='resource' and item['status']=='ok']
    for item in resource_rows:
        r=item['data']
        if isinstance(r.get('conflict'),bool):
            out.append({'kind':'fact','text':f"{r['resourceType']} {r['resourceCode']} 在 {r['start']} 至 {r['end']} "
                       + ('存在占用冲突。' if r['conflict'] else '未查到占用冲突，开工仍需核对设备状态和派工资格。'),
                        'refs':[item['id']]})
    otd = [item for item in evidence if item['tool']=='otd' and item['status']=='ok']
    for item in otd:
        r=item['data']
        rate = f"{r['otdRate']}%" if r.get('otdRate') is not None else '无有效分母'
        out.append({'kind':'fact','text':f"{r['period']} 准时交付率 {rate}（按时完工 {r.get('onTimeCount','—')} / 到期工单 {r.get('dueCount','—')}）。按课程看板口径，剔除已取消和已赶工工单。",'refs':[item['id']]})
    if len(otd)==2 and all(x['data'].get('otdRate') is not None for x in otd):
        early,late=sorted(otd,key=lambda x:x['data']['period'])
        delta=Decimal(str(late['data']['otdRate']))-Decimal(str(early['data']['otdRate']))
        out.append({'kind':'fact','text':f"{late['data']['period']} 较 {early['data']['period']} 变化 {delta:+.2f} 个百分点。",'refs':[early['id'],late['id']]})
        previous = {r['workshop']:Decimal(str(r['otdRate'])) for r in early['data'].get('byWorkshop',[])}
        changes = [(Decimal(str(r['otdRate']))-previous[r['workshop']],r['workshop'])
                   for r in late['data'].get('byWorkshop',[]) if r['workshop'] in previous]
        if changes:
            decline, _ = min(changes)
            if decline < 0:
                workshops = '、'.join(name for delta,name in sorted(changes) if delta == decline)
                out.append({'kind':'fact','text':f"在两期都有到期工单的可见车间中，{workshops} 的准时交付率下滑最多（{-decline:.2f} 个百分点）。",'refs':[early['id'],late['id']]})
    for tool,label,key in [('assignments','派工','status'),('labor','工时','laborNo'),('inspection','检验','result'),
                           ('quality','合格率统计','passRate'),('exports','报表','instanceNo'),('alerts','预警','alertLevel')]:
        if tool not in data: continue
        sample = rows(tool)
        if sample:
            add(tool,f"当前可见{label}记录 {len(sample)} 条。首条记录的{FIELDS.get(key,key)}为 {sample[0].get(key,'未登记')}。")
        else:
            add(tool,f"本次查询范围内未取得{label}记录。",'unknown')
    if 'snapshot' in data:
        r=get('snapshot')
        add('snapshot',f"下达快照记录的零件版本为 {r.get('partVersion',r.get('part_version','—'))}，工艺版本为 {r.get('routeVersion',r.get('route_version','—'))}。")
    if 'part' in data:
        r=get('part')
        add('part',f"{r.get('partNo','—')} {r.get('partName','')} 的当前图号为 {r.get('drawingNo','—')}，主数据版本 {r.get('versionNo','—')}。")
    if 'route' in data:
        r=get('route')
        add('route',f"已读取当前路线 {r.get('routeCode','—')} 及其工序清单。")
    if 'bom' in data:
        add('bom',f"当前零件 BOM 读取到 {len(rows('bom'))} 条用料明细。历史工单的用料按该工单的领料定额核对。")
    if 'knowledge' in data and rows('knowledge'):
        add('knowledge','找到可核对的现行规程。打开证据查看原文、适用版本和生效日期。')
    if 'delivery' in groups:
        refs = [x['id'] for x in evidence if x['status']=='ok' and x['tool'] in
                ('order','operations','feeding','supply_risk','resource','inspection','assignments')]
        if 'operations' in data:
            hours = remaining_processing_hours(get('operations'))
            if hours is not None:
                add('operations',f'假设扩展仓供料恢复，按工序定额估算，剩余标准加工量约需 {hours:.2f} 小时。设备和人员排班、等待与检验时间需另行核对。','inference')
        out.append({'kind':'unknown','text':'交付时间仍待确认。需要将剩余工序安排到实际可用的设备、人员和检验时段，再判断能否赶上。','refs':refs})
    return out


def records(item):
    return item.get('records',[]) if isinstance(item,dict) else []


FIELDS = {'status':'状态','laborNo':'工时单号','result':'判定','passRate':'合格率（%）','instanceNo':'报表号','alertLevel':'等级'}
