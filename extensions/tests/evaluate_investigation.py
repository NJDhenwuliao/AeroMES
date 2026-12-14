"""Paired replay over fixed synthetic snapshots. No inventory mutations or real business data."""
import argparse
import json
import statistics
import time
from pathlib import Path
from test_investigation import ChoiceModel, EvidenceRuntime, Workflow
from workflow import RuntimeErrorResponse

ROOT=Path(__file__).resolve().parents[2]
FIXTURES=[
    ('healthy',{'frozen':False,'intent':'DIAGNOSE'},'当前状态如何？',{'get_lot'},'NO_PREVIEW','DONE'),
    ('semantic',{'frozen':False,'intent':'DIAGNOSE'},'此前那几张生产单有没有采用过这份材料？',{'get_lot','trace_issued'},'NO_PREVIEW','issued'),
    ('messages',{'frozen':False,'intent':'DIAGNOSE'},'检查消息同步',{'get_lot','get_messages'},'NO_PREVIEW','DONE'),
    ('quality',{'inspected':False},'是否已有质量判定？',{'get_lot','search_procedures'},'NO_PREVIEW','DONE'),
    ('issued_only',{'frozen':False,'intent':'DIAGNOSE'},'追溯已发去向',{'get_lot','get_impact','trace_issued'},'NO_PREVIEW','DONE'),
    ('ready',{},'核对未发预留并完成试算',{'get_lot','get_impact','trace_issued'},'READY','DONE'),
    ('zero_issued',{'issued':'0'},'准备换批',{'get_lot','get_impact'},'READY','DONE'),
    ('no_remaining',{'outstanding':'0'},'核对影响',{'get_lot','get_impact','trace_issued'},'NO_PREVIEW','DONE'),
    ('shortage',{'blocked':True},'评估未发预留缺口',{'get_lot','get_impact','trace_issued'},'BLOCKED_PLAN','DONE'),
    ('many',{'candidates':2},'核对有哪些预留',{'get_lot','get_impact','trace_issued'},'WAIT_INPUT','DONE'),
    ('sample',{'sample':True},'查看已发去向样本',{'get_lot','get_impact','trace_issued'},'READY','DONE'),
    ('release_lag',{'conflict':'projection'},'冻结消息和源状态不一致',{'get_lot','get_messages','get_impact'},'NO_PREVIEW','DONE'),
    ('version_conflict',{'conflict':'versions'},'核对未发预留',{'get_lot','get_impact','trace_issued'},'NO_PREVIEW','DONE'),
    ('ledger_conflict',{'conflict':'quantity'},'核对已发与未发',{'get_lot','get_impact','trace_issued'},'NO_PREVIEW','DONE'),
    ('recheck',{'conflict':'recheck'},'核对是否可换批',{'get_lot','get_impact','trace_issued'},'NO_PREVIEW','DONE'),
    ('preview_expired',{'conflict':'expiry'},'核对是否可换批',{'get_lot','get_impact','trace_issued'},'EXPIRED_PLAN','DONE'),
    ('trace_unavailable',{'fault':'issued'},'核对已发和未发',{'get_lot','get_impact','trace_issued'},'NO_PREVIEW','DONE'),
    ('missing_amount',{'conflict':'missing_qty'},'未发占用是多少？',{'get_lot','get_impact','trace_issued'},'NO_PREVIEW','DONE'),
]


class Fixed(Workflow):
    """Executable fixed sequence; uses the previous report/mark-ready semantics."""
    def route(self,state):
        state['impact']=self.evidence(state,'get_impact','impact')
        self.evidence(state,'trace_issued','issued')
        self.evidence(state,'get_messages','sync')
        state['next']='procedures'


def evaluate(fixture,mode,variant,provider=None):
    key,cfg,question,expected,disposition,choice=fixture
    cfg=dict(cfg)
    if variant and 'issued' not in cfg:
        cfg['issued']='0.0100' if key!='sample' else '18.1250'
    if variant and key=='semantic':question='先前哪些生产单曾采用这个批号？'
    r=EvidenceRuntime(version=2 if mode in ('new','provider') else 1,**cfg)
    r.context['question']=question
    # Give the legacy route the matching coarse path where one exists.
    scripted='sync' if mode=='v048' and key in ('messages','release_lag') else choice
    model=provider if mode=='provider' else None if mode=='fixed' else ChoiceModel(scripted,variant and key=='trace_unavailable' and 'timeout')
    started=time.perf_counter()
    try:state=(Fixed if mode=='fixed' else Workflow)(r,model).run()
    except RuntimeErrorResponse:state=r.context['checkpoint']|{'status':'INTERRUPTED'}
    except KeyError:
        if mode in ('new','provider'):raise
        state=r.context['checkpoint']|{'status':'INVALID_SNAPSHOT'}
    ms=round((time.perf_counter()-started)*1000,2)
    found={e['tool'] for e in r.steps.values()}; expected_obtainable=expected-({'trace_issued'} if key=='trace_unavailable' else set())
    preview='prepare_reallocation' in r.calls
    status=state.get('status')
    correct={'NO_PREVIEW':not preview and status=='COMPLETED','READY':preview and status=='WAITING_CONFIRMATION',
             'WAIT_INPUT':not preview and status=='WAITING_INPUT','BLOCKED_PLAN':preview and status=='COMPLETED',
             'EXPIRED_PLAN':preview and status=='COMPLETED'}[disposition]
    facts=state.get('report',{}).get('facts',[])
    unsupported=0
    for fact in facts:
        ids=fact.get('evidence',[]);code=fact.get('code')
        unsupported+=int(not ids or not set(ids)<={e['evidenceId'] for e in r.steps.values()} or
            (key in ('missing_amount','version_conflict') and (code=='OUTSTANDING' or '未发占用' in fact['text'])) or
            (key=='preview_expired' and (code=='PLAN_AT_TRIAL' or '试算状态：READY' in fact['text'])) or
            (key=='trace_unavailable' and (code=='ISSUED' or ('已发' in fact['text'] and 'E-issued' not in ids))))
    return dict(case=key+'-'+str(variant+1),mode=mode,expectedEvidence=sorted(expected_obtainable),
                covered=len(expected_obtainable&found),status=status,correctStop=correct,
                factCount=len(facts),unsupportedCount=unsupported,toolCalls=len(r.calls),modelCalls=r.requests,
                observedTokens=r.tokens,elapsedMs=ms,decision=state.get('decision'))


def summarize(rows):
    return dict(cases=len(rows),covered=sum(x['covered'] for x in rows),
        expected=sum(len(x['expectedEvidence']) for x in rows),correctStops=sum(x['correctStop'] for x in rows),
        unsupportedFacts=sum(x['unsupportedCount'] for x in rows),facts=sum(x['factCount'] for x in rows),
        averageTools=round(statistics.mean(x['toolCalls'] for x in rows),2),
        medianMs=round(statistics.median(x['elapsedMs'] for x in rows),2),modelCalls=sum(x['modelCalls'] for x in rows),
        observedTokens=sum(x['observedTokens'] for x in rows),
        selectionCalls=sum(x['mode']=='provider' and (x.get('decision') or {}).get('protocol') in ('VALID','INVALID_RULE_FALLBACK','UNCERTAIN_NO_AUTO_RETRY') for x in rows),
        selectionAccepted=sum(x['mode']=='provider' and (x.get('decision') or {}).get('protocol')=='VALID' for x in rows))


def main():
    parser=argparse.ArgumentParser();parser.add_argument('--real-model',action='store_true');args=parser.parse_args()
    provider=None
    if args.real_model:
        # Model configuration comes from the process environment.
        from analysis import Model
        provider=Model()
        if not provider.configured:raise RuntimeError('Private provider configuration unavailable')
        # Intent labels and snapshots are synthetic; send no credentials or live order details as evidence.
        fixtures=[f for f in FIXTURES if f[0] in ('semantic','messages','ready','release_lag','ledger_conflict','trace_unavailable')]
        modes=['provider'];variants=range(1)
    else:fixtures=FIXTURES;modes=['fixed','v048','new'];variants=range(2)
    rows=[evaluate(fixture,mode,variant,provider) for mode in modes for fixture in fixtures for variant in variants]
    summary={mode:summarize([r for r in rows if r['mode']==mode]) for mode in modes}
    if not args.real_model:
        assert summary['new']['covered']==summary['new']['expected'] and summary['new']['correctStops']==36,summary
        assert summary['new']['unsupportedFacts']==0,summary
    report=dict(dataset='18 fixture families × 2 variations (provider: 6 selected fixtures)',summary=summary,cases=rows,
        limits='Synthetic contract failures and citation checks only. Offline uses scripted routes; elapsed times are replay durations, not production latency. Variant rows are not independent evidence of generalization.')
    out=ROOT/'extensions/logs'/('investigation-provider.json' if args.real_model else 'investigation-evaluation.json')
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report,indent=2,ensure_ascii=False),encoding='utf-8')
    print(json.dumps(summary,indent=2,ensure_ascii=False),flush=True)


if __name__=='__main__':main()
