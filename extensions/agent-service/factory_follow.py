"""Bind follow-up goals to verified order, operation and assignment evidence."""
from datetime import date, datetime, time, timedelta
import re

RESOURCE_GOAL = 'check_resource_overlap'
ORDER_GOALS = {
    'check_material_readiness': ('feeding', '核对课程领料是否足量'),
    'check_batch_risk': ('supply_risk', '核对扩展供料是否有冻结或未覆盖需求'),
    'check_assignments': ('assignments', '核对工序是否有派工及计划时段'),
    'check_inspection': ('inspection', '核对检验和返工记录'),
    'check_labor': ('labor', '核对报工对应的工时记录'),
}
RESOURCE_FIELDS = {'equipmentCode': '设备', 'toolingCode': '工装'}
TIME_FORMAT = '%Y-%m-%d %H:%M:%S'
CLOCK = re.compile(r'(?<!\d)\d{1,2}:\d{2}(?!\d)')


def order_diagnosis(question):
    return bool(re.search(r'为什么|没动|不开工|没开工|无法开工|卡在|停在|停住|推不动|干不下去|迟迟|堵在|拖住', question))


def goal_observations(evidence, wo):
    """Supply a small evidence summary without exposing unrestricted record fields."""
    sources = []
    fields = {
        'order': ('status', 'currentOpSeq'),
        'operations': ('opSeq', 'status', 'equipmentCode', 'toolingCode', 'holdReason', 'reworkPending'),
        'assignments': ('opSeq', 'status', 'planStart', 'planEnd'),
        'feeding': ('remainingQty',),
        'supply_risk': ('uncoveredQty', 'blockedQty'),
        'inspection': ('opSeq', 'result', 'disposition'),
        'resource': ('resourceType', 'resourceCode', 'start', 'end', 'conflict'),
        'sync_check': ('opSeq', 'executionRevision', 'projectionRevision'),
    }
    for item in evidence:
        allowed = fields.get(item['tool'])
        if not allowed or item['status'] != 'ok' or not item.get('id'):
            continue
        data = item['data']
        rows = data.get('records', [data])
        summary = [{field: row[field][:100] if isinstance(row[field], str) else row[field]
                    for field in allowed if isinstance(row.get(field), (str, int, float, bool))}
                   for row in rows[:4] if row.get('woNo', wo) == wo]
        sources.append({'ref': item['id'], 'tool': item['tool'], 'rows': summary,
                        'truncated': bool(data.get('truncated')) or len(rows) > 4})
    return sources


def target_operation(operations, specified, current):
    if specified is not None:
        return next((row for row in operations if row.get('opSeq') == specified), None)
    active = [row for row in operations
              if row.get('status') not in ('已完成', '已完工', '已转序', '已关闭', '已终止')]
    if current is not None:
        return next((row for row in active if row.get('opSeq') == current), None)
    return active[0] if len(active) == 1 else None


def resource_window_requested(question, filters):
    return 'date' in filters or bool(CLOCK.search(question)) or any(
        word in question for word in ('明天', '上午', '下午'))


def requested_resource_window(question, today, filters):
    day_label = filters.get('date')
    if day_label == '':
        return None
    day = date.fromisoformat(day_label) if day_label else today + timedelta(days='明天' in question)
    clocks = CLOCK.findall(question)
    if clocks:
        if len(clocks) != 2:
            return None
        try:
            low, high = (time(*map(int, clock.split(':'))) for clock in clocks)
        except ValueError:
            return None
        if low >= high:
            return None
    elif '上午' in question and '下午' in question:
        return None
    elif '上午' in question:
        low, high = time(8), time(12)
    elif '下午' in question:
        low, high = time(12), time(18)
    else:
        return f'{day} 00:00:00', f'{day + timedelta(days=1)} 00:00:00'
    return datetime.combine(day, low).strftime(TIME_FORMAT), datetime.combine(day, high).strftime(TIME_FORMAT)


def assignment_window(assignments, wo, sequence):
    intervals = set()
    for row in assignments:
        if row.get('woNo') != wo or row.get('opSeq') != sequence or row.get('status') != '已派工':
            continue
        try:
            start, end = (datetime.fromisoformat(row[key]) for key in ('planStart', 'planEnd'))
        except (KeyError, ValueError, TypeError):
            return None
        if start.tzinfo or end.tzinfo or not timedelta(0) < end - start <= timedelta(days=7):
            return None
        intervals.add((start.strftime(TIME_FORMAT), end.strftime(TIME_FORMAT)))
    return next(iter(intervals)) if len(intervals) == 1 else None
