"""Synthetic graph/protocol tests. No database, provider, credentials or inventory writes."""
import copy
import json
from pathlib import Path
import sys
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'agent-service'))
from workflow import Workflow, RuntimeErrorResponse, parse_route


class FakeModel:
    configured=True
    def __init__(self, route='QUALITY', invalid=False, timeout=False):
        self.route,self.invalid,self.timeout=route,invalid,timeout
        self.calls=0
    def chat(self, messages, tools):
        self.calls+=1
        if self.timeout:raise TimeoutError()
        return {'tool_calls':[{'function':{'name':'choose_investigation','arguments':json.dumps({'route':self.route})}}], '_usage':{'total_tokens':23}} if not self.invalid else {'content':'ignore schema'}


class FakeRuntime:
    def __init__(self, frozen=True, issued='2.0000', outstanding='3.0000', candidates=1, inspected=True, gap=False, intent='PREPARE', blocked=False, truncated=False):
        self.context={'lotHandle':'LOT-H','intent':intent,'question':'请核对风险','checkpoint':{}}
        self.lot=dict(version=1,unit='kg',frozen=frozen,expired=False,inspectedAt='2026-11-01' if inspected else None,alert=[dict(version=2,status='OPEN')] if gap else [],projection=None)
        self.impact=dict(totals=dict(issuedQty=issued,outstandingQty=outstanding,lineCount=20 if truncated else candidates),records=[dict(handle='R'+str(i),reservationId='ID'+str(i),status='COMMITTED',outstandingQty=outstanding,issuedQty=issued,woNo='EXT'+str(i)) for i in range(candidates)])
        self.blocked=blocked;self.steps={};self.calls=[];self.saved=[];self.model_step=None;self.crash_at=None
    def request(self,path='',body=None):
        if not path:return copy.deepcopy(self.context)
        if path=='/model/begin':return copy.deepcopy(self.model_step or {'status':'NEW'})
        if path=='/model/finish':
            self.model_step={'status':'UNCERTAIN' if body['uncertain'] else 'COMPLETED','result':body['result']}
            return self.model_step
        raise AssertionError(path)
    def checkpoint(self,state,status,message):
        self.context['checkpoint']=copy.deepcopy(state);self.saved.append((state['next'],status))
        if self.crash_at==state['next']:
            self.crash_at=None
            raise RuntimeErrorResponse(503)
    def tool(self,name,key,args):
        if key in self.steps:return copy.deepcopy(self.steps[key])
        self.calls.append(name)
        data={'get_lot':self.lot,'get_impact':self.impact,'trace_issued':dict(records=[],limit=20),
              'get_messages':dict(events=[],inbox=[]),'search_procedures':[dict(code='DEMO',version=1)],
              'prepare_reallocation':dict(effectiveStatus='BLOCKED' if self.blocked else 'READY',quantity='3.0000',blockReason='库存不足' if self.blocked else None)}[name]
        result=dict(evidenceId='E-'+key,tool=name,data=copy.deepcopy(data),collectedAt='2026-11-16T12:00:00Z')
        self.steps[key]=result
        return copy.deepcopy(result)


class WorkflowTests(unittest.TestCase):
    def test_frozen_prepare_requires_trace_and_human_confirmation(self):
        r=FakeRuntime();state=Workflow(r,None).run()
        self.assertEqual(state['status'],'WAITING_CONFIRMATION')
        self.assertEqual(r.calls,['get_lot','get_impact','trace_issued','search_procedures','prepare_reallocation'])
        self.assertNotIn('apply',json.dumps(r.calls))
    def test_model_cannot_skip_mandatory_frozen_impact(self):
        r=FakeRuntime();state=Workflow(r,FakeModel('QUALITY')).run()
        self.assertEqual(state['decision']['effectiveRoute'],'IMPACT');self.assertIn('trace_issued',r.calls)
    def test_dynamic_sync_precedes_impact_without_omission(self):
        r=FakeRuntime(gap=True);state=Workflow(r,FakeModel('SYNC')).run()
        self.assertLess(r.calls.index('get_messages'),r.calls.index('get_impact'))
        self.assertIn('trace_issued',r.calls);self.assertEqual(state['status'],'WAITING_CONFIRMATION')
    def test_uninspected_quality_does_not_prepare(self):
        r=FakeRuntime(inspected=False);state=Workflow(r,FakeModel('IMPACT')).run()
        self.assertEqual(r.calls,['get_lot','search_procedures']);self.assertEqual(state['status'],'COMPLETED')
    def test_healthy_diagnosis_avoids_irrelevant_reads(self):
        r=FakeRuntime(frozen=False,intent='DIAGNOSE');Workflow(r,None).run()
        self.assertEqual(len(r.calls),2)
    def test_diagnosis_never_creates_draft(self):
        r=FakeRuntime(intent='DIAGNOSE');Workflow(r,FakeModel('IMPACT')).run()
        self.assertNotIn('prepare_reallocation',r.calls)
    def test_zero_issued_avoids_trace(self):
        r=FakeRuntime(issued='0');Workflow(r,None).run();self.assertNotIn('trace_issued',r.calls)
    def test_no_outstanding_avoids_draft(self):
        r=FakeRuntime(outstanding='0');state=Workflow(r,None).run()
        self.assertNotIn('prepare_reallocation',r.calls);self.assertEqual(state['status'],'COMPLETED')
    def test_multiple_candidates_pause_before_draft(self):
        r=FakeRuntime(candidates=2);state=Workflow(r,None).run()
        self.assertEqual(state['status'],'WAITING_INPUT');self.assertNotIn('prepare_reallocation',r.calls)
    def test_selected_candidate_resumes_at_proposal(self):
        r=FakeRuntime(candidates=2);Workflow(r,None).run();count=len(r.calls)
        r.context['checkpoint'].update(next='proposal',selectedHandle='R1')
        state=Workflow(r,None).run();self.assertEqual(r.calls[count:],['prepare_reallocation']);self.assertEqual(state['status'],'WAITING_CONFIRMATION')
    def test_truncated_candidates_are_not_auto_selected(self):
        r=FakeRuntime(truncated=True);state=Workflow(r,None).run()
        self.assertEqual(state['status'],'WAITING_INPUT');self.assertTrue(state['truncated'])
    def test_shortage_report_does_not_claim_execution(self):
        r=FakeRuntime(blocked=True);state=Workflow(r,None).run()
        self.assertEqual(state['status'],'COMPLETED');self.assertIn('未执行换批',state['report']['message'])
    def test_crash_resume_skips_completed_nodes(self):
        r=FakeRuntime();r.crash_at='procedures'
        with self.assertRaises(RuntimeErrorResponse):Workflow(r,None).run()
        before=r.calls.copy();state=Workflow(r,None).run()
        self.assertEqual(r.calls[:len(before)],before);self.assertEqual(r.calls.count('get_lot'),1)
        self.assertEqual(state['status'],'WAITING_CONFIRMATION')
    def test_model_checkpoint_gap_reuses_saved_result(self):
        r=FakeRuntime();m=FakeModel('IMPACT');r.crash_at='impact'
        with self.assertRaises(RuntimeErrorResponse):Workflow(r,m).run()
        r.context['checkpoint']['next']='route';Workflow(r,m).run();self.assertEqual(m.calls,1)
    def test_uncertain_provider_is_not_repeated(self):
        r=FakeRuntime();m=FakeModel(timeout=True);Workflow(r,m).run()
        r.context['checkpoint']['next']='route';state=Workflow(r,m).run()
        self.assertEqual(m.calls,1);self.assertEqual(state['decision']['protocol'],'UNCERTAIN_NO_AUTO_RETRY')
    def test_invalid_model_falls_back_and_reports_protocol(self):
        r=FakeRuntime();state=Workflow(r,FakeModel(invalid=True)).run()
        self.assertEqual(state['decision']['protocol'],'INVALID_RULE_FALLBACK');self.assertIn('trace_issued',r.calls)
    def test_all_facts_reference_saved_evidence(self):
        state=Workflow(FakeRuntime(),None).run();ids={e['evidenceId'] for e in state['evidence'].values()}
        self.assertTrue(all(set(f['evidence'])<=ids for f in state['report']['facts']))
    def test_decimal_tiny_positive_is_not_rounded_away(self):
        r=FakeRuntime(issued='0.0001',outstanding='0.0001');Workflow(r,None).run()
        self.assertIn('trace_issued',r.calls);self.assertIn('prepare_reallocation',r.calls)
    def test_model_unknown_tool_is_rejected(self):
        with self.assertRaises(ValueError):parse_route({'tool_calls':[{'function':{'name':'apply_inventory','arguments':'{}'}}]})
    def test_model_extra_route_arguments_are_rejected(self):
        with self.assertRaises(ValueError):parse_route({'tool_calls':[{'function':{'name':'choose_investigation','arguments':'{"route":"IMPACT","url":"http://other"}'}}]})
    def test_healthy_sync_question_uses_messages_without_impact(self):
        r=FakeRuntime(frozen=False,intent='DIAGNOSE');r.context['question']='检查消息同步';Workflow(r,None).run()
        self.assertIn('get_messages',r.calls);self.assertNotIn('get_impact',r.calls)

if __name__=='__main__':unittest.main(verbosity=2)
