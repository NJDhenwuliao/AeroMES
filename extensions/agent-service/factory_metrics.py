"""Compile natural-language metric questions into bounded, typed requests."""
import re
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

Metric = Literal['otd', 'late_orders', 'pass_rate', 'first_pass_rate', 'reported_qty']
Dimension = Literal['month', 'workshop', 'part', 'equipment']
Sort = Literal['asc', 'desc', 'declined', 'improved']

METRICS = {
    'otd': '准时交付率', 'late_orders': '未准时完工单数', 'pass_rate': '检验合格率',
    'first_pass_rate': '一次通过率', 'reported_qty': '工序报工量',
}
DIMENSIONS = {'month': '月份', 'workshop': '车间', 'part': '零件', 'equipment': '设备'}
RATE_METRICS = {'otd', 'pass_rate', 'first_pass_rate'}


class MetricFilters(BaseModel):
    model_config = ConfigDict(extra='forbid')
    workshop: str | None = None
    part: str | None = None
    equipment: str | None = None


class MetricIntent(BaseModel):
    model_config = ConfigDict(extra='forbid')
    metric: Metric
    dimensions: list[Dimension] = Field(default_factory=list, max_length=2)
    sort: Sort = 'desc'
    filters: MetricFilters = Field(default_factory=MetricFilters)


def parse_question(question, periods, previous=None, proposed=None):
    """Resolve explicit terms and inherited parameters before trusting model suggestions."""
    lower = question.lower()
    terms = {
        'first_pass_rate': ('一次通过率', '一次合格率', '首检通过率', '首检合格率', '首检良率'),
        'otd': ('准时交付率', '准交率', '按期交付率', 'otd'),
        'late_orders': ('未准时完工', '延期工单数', '逾期工单数', '几单延期', '多少单逾期'),
        'pass_rate': ('合格率', '质量统计', '良率'),
        'reported_qty': ('报工量', '报工数量', '报了多少件', '生产报工数'),
    }
    explicit = [metric for metric, words in terms.items() if any(word in lower for word in words)]
    if 'first_pass_rate' in explicit:
        explicit = [metric for metric in explicit if metric != 'pass_rate']
    if len(explicit) > 1:
        return None, '请先选一个指标，同一指标可以按两个维度查看。'

    grouped = []
    aliases = {
        'month': r'按月|逐月|每月|月份.{0,5}(?:分组|拆|对比)',
        'workshop': r'按.{0,5}车间|各车间|每个车间|哪个车间|车间.{0,5}(?:分组|拆|排名)',
        'part': r'按.{0,5}零件|各零件|每个零件|哪个零件|零件.{0,5}(?:分组|拆|排名)',
        'equipment': r'按.{0,5}(?:设备|机台)|各设备|各机台|哪台设备|每台设备|设备.{0,5}(?:分组|拆|排名)',
    }
    for dim, pattern in aliases.items():
        match = re.search(pattern, question)
        if match:
            grouped.append((match.start(), dim))
    dims = [dim for _, dim in sorted(grouped)]
    paired = re.search(r'按\s*(月份|月|车间|零件|设备|机台)\s*(?:和|与|、|及)\s*(月份|月|车间|零件|设备|机台)', question)
    if paired:
        names = {'月份':'month','月':'month','车间':'workshop','零件':'part','设备':'equipment','机台':'equipment'}
        dims = list(dict.fromkeys([names[paired[1]], names[paired[2]], *dims]))
    if len(dims) > 2:
        return None, '请选择最多两个统计维度。'

    from_context = bool(previous and not explicit and any(word in question for word in (
        '这个指标','刚才的统计','同样的口径','再按','换成','继续对比'
    )))
    if not explicit and not from_context and not proposed:
        return None, '请选择一个统计指标，例如准时交付率、未准时完工单数、检验合格率或工序报工量。'
    metric = explicit[0] if explicit else previous['metric'] if from_context else proposed.metric
    if not dims:
        dims = (list(previous['dimensions']) if from_context else list(proposed.dimensions) if proposed else [])
    dims = list(dict.fromkeys(dims))
    filters = dict(previous['filters']) if from_context else {}
    if proposed:
        for key, value in proposed.filters.model_dump(exclude_none=True).items():
            if value and value.casefold() in lower:
                filters[key] = value
    for key, regex in {
        'workshop': r'(?<![A-Za-z0-9_-])(W[0-9]{2})(?![A-Za-z0-9_-])',
        'part': r'(?<![A-Za-z0-9_-])(PRT-[A-Za-z0-9_-]{1,54})(?![A-Za-z0-9_-])',
        'equipment': r'(?<![A-Za-z0-9_-])(EQ-[A-Za-z0-9_-]{1,55})(?![A-Za-z0-9_-])',
    }.items():
        match = re.search(regex, question, re.I)
        if match:
            filters[key] = match[1]
    if re.search(r'全厂|所有车间', question):
        filters.pop('workshop', None)
    if re.search(r'全部零件|所有零件', question):
        filters.pop('part', None)
    if re.search(r'全部设备|所有设备', question):
        filters.pop('equipment', None)

    if metric in ('otd','late_orders') and ('equipment' in dims or 'equipment' in filters):
        return None, '交付指标以工单为单位，可按月份、车间或零件查看。设备可以分析工序报工量和检验合格率。'
    if re.search(r'由.{0,8}导致|造成.{0,8}延|因.{0,8}延期|归因|贡献了多少延期', question):
        return None, '延期归因需要已确认的异常原因。可以先统计未准时完工单数，再打开具体工单核对。'

    start, end = min(periods), max(periods)
    same_period = bool(previous and (from_context or '同期' in question or '同一期间' in question))
    if same_period and not re.search(r'\d{4}[-年]|\d{1,2}月|本月|这个月|上月|上个月|近[一二三四五六七八九十0-9]+个月|今年|去年|环比',question):
        start,end = previous['start'],previous['end']
    if not start[:4].isdigit() or not end[:4].isdigit():
        return None, '请提供有效统计月份。'
    span = (int(end[:4])-int(start[:4]))*12 + int(end[5:])-int(start[5:])
    if not 0 <= span < 12:
        return None, '请选择十二个月以内的统计区间。'
    if re.search(r'下降最多|下滑最多|降幅|跌得',question):
        sort = 'declined'
    elif re.search(r'增长最多|提升最多|涨幅|增幅|改善最多',question):
        sort = 'improved'
    elif re.search(r'最低|最少|从低|从少|升序',question):
        sort = 'asc'
    else:
        sort = proposed.sort if proposed else 'desc'
    if sort in ('declined','improved') and (start == end or 'month' in dims):
        if re.search(r'降幅|涨幅|增幅|下降最多|下滑最多|增长最多|提升最多|改善最多|跌得',question):
            return None, '变化排行需要两个不同月份。可问「本月与上月比较，哪个车间准时交付率下降最多」。'
        sort = 'desc'
    return {'metric':metric,'dimensions':dims,'start':start,'end':end,'sort':sort,'filters':filters}, None


def metric_findings(evidence):
    data = evidence['data']
    spec = data['spec']
    metric = spec['metric']
    is_rate = metric in RATE_METRICS
    source = data['total']
    suffix = '%' if is_rate else ' 单' if metric == 'late_orders' else ' 件'
    value = '暂无有效样本' if source['value'] is None else str(source['value']) + suffix
    period = spec['start'] if spec['start'] == spec['end'] else spec['start']+' 至 '+spec['end']
    label = METRICS[metric]
    if is_rate and source['denominator']:
        value += f"（{source['numerator']} / {source['denominator']}）"
    scope = data.get('scopeWorkshop', '授权范围')
    findings = [{'kind':'fact','text':f'{period} · {scope} · {label} {value}。','refs':[evidence['id']]}]
    if spec['sort'] in ('declined','improved'):
        groups = data['groups']
        delta = groups[0].get('delta') if groups else None
        if delta is not None and (delta < 0 if spec['sort']=='declined' else delta > 0):
            names = [' / '.join(row['dimensions'].values()) or scope for row in groups if row.get('delta') == delta]
            name = '、'.join(names)
            unit = ' 个百分点' if is_rate else suffix
            findings.append({'kind':'fact','text':f"{name} 的{label}，{spec['end']} 较 {spec['start']} 变化 {delta:+g}{unit}。",
                             'refs':[evidence['id']]})
        else:
            text = '两期都有有效样本的分组中，未发现所问方向的变化。' if delta is not None else '暂无两期都具备有效样本的分组。'
            findings.append({'kind':'fact','text':text,'refs':[evidence['id']]})
    if source['excluded']:
        findings.append({'kind':'unknown','text':f"有 {source['excluded']} 条数量异常或缺失的记录，已从计算中排除。",
                         'refs':[evidence['id']]})
    return findings
