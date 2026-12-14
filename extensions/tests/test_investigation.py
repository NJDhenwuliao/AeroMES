"""Business contract tests on durable, synthetic tool envelopes; no model credentials."""
import copy
import json
import unittest
from test_workflow import FakeRuntime, Workflow, RuntimeErrorResponse


class EvidenceRuntime(FakeRuntime):
    def __init__(self, version=2, fault=None, conflict=None, sample=False, **data):
        super().__init__(**data)
        self.context['investigationVersion']=version
        self.fault=fault;self.conflict=conflict;self.sample=sample
        self.model_steps={};self.requests=0;self.tokens=0
        self.impact['sourceLotVersion']=1
        if conflict=='projection':
            self.lot.update(frozen=False,alert=[dict(id='A',version=2,status='RELEASED')],projection=dict(sourceVersion=1,sourceStatus='OPEN'))
            self.context['riskOrigin']=dict(alertId='A',openedVersion=1)
        if conflict=='versions':self.impact['sourceLotVersion']=2
        if conflict=='missing_qty':del self.impact['totals']['outstandingQty']

    def request(self,path='',body=None):
        if path=='/model/begin':
            if any(step['status']=='UNCERTAIN' for step in self.model_steps.values()):return {'status':'UNCERTAIN'}
            return self.model_steps.get(body['key'],{'status':'NEW'})
        if path=='/model/finish':
            self.requests+=1
            self.tokens+=body.get('result',{}).get('usage',{}).get('total_tokens',0)
            self.model_steps[body['key']]={'status':'UNCERTAIN' if body['uncertain'] else 'COMPLETED','result':body['result']}
            return self.model_steps[body['key']]
        return super().request(path,body)

    def tool(self,name,key,args):
        if key in self.steps:return copy.deepcopy(self.steps[key])
        now='2026-11-17T00:00:00Z'
        if self.fault==key:
            self.calls.append(name)
            raise RuntimeErrorResponse(503)
        if name=='trace_issued':
            n=self.impact['totals']['issuedQty']
            if self.conflict=='quantity':n='1.1000'
            rows=[] if float(n)==0 else [dict(woNo='EXT-1',quantity=n if not self.sample else '0.1000')]
            data=dict(records=rows,totals=dict(issuedQty=n,lineCount=len(rows)+int(self.sample)),limit=20,sourceLotVersion=1)
        elif key=='lot_check':
            data={**self.lot,'version':2} if self.conflict=='recheck' else self.lot
        elif name in ('prepare_reallocation','prepare_comparison'):
            plan=dict(id='p1',effectiveStatus='BLOCKED' if self.blocked else 'READY',quantity='3.0000',
                      planHash='abc',expiresAt='2026-11-16T12:00:00Z' if self.conflict=='expiry' else '2026-11-18T12:00:00Z')
            if name=='prepare_comparison':
                plan.update(strategy='KEEP_THEN_FEFO',metrics=dict(keptQty='1',targetCount=1,expiringQty7Days='0'))
                data=dict(id='g1',options=[plan],distinctAllocations=1)
            else:data=plan
        else:
            return super().tool(name,key,args)
        self.calls.append(name)
        self.steps[key]=dict(evidenceId='E-'+key,tool=name,data=copy.deepcopy(data),collectedAt=now)
        return copy.deepcopy(self.steps[key])


class ChoiceModel:
    configured=True
    def __init__(self,step='DONE',fault=None):
        self.step=step;self.fault=fault;self.calls=0
    def chat(self,messages,tools):
        self.calls+=1
        if self.fault=='timeout':raise TimeoutError()
        name=tools[0]['function']['name']
        args={'step':self.step} if name=='choose_next_evidence' else {'route':'SYNC' if self.step=='sync' else 'IMPACT'}
        if self.fault=='invalid':args['target']='unrelated'
        return {'tool_calls':[{'function':{'name':name,'arguments':json.dumps(args)}}],'_usage':{'total_tokens':40}}


class InvestigationTests(unittest.TestCase):
    def run_case(self,model=None,question='核对风险',**case):
        r=EvidenceRuntime(**case);r.context['question']=question
        return r,Workflow(r,model).run()
    def codes(self,state,key='facts'):
        return {x['code'] for x in state['report'][key]}
    def test_model_can_add_an_unlisted_required_semantic_read(self):
        r,s=self.run_case(ChoiceModel('issued'),question='此前那几张生产单是否涉及此料？',frozen=False,intent='DIAGNOSE')
        self.assertEqual(r.calls,['get_lot','trace_issued'])
        self.assertIn('ISSUED',self.codes(s))
        self.assertEqual(s['investigationTrace'][-1]['mode'],'llm')
    def test_done_never_omits_mandatory_issued_or_recheck(self):
        r,s=self.run_case(ChoiceModel())
        self.assertEqual(r.calls,['get_lot','get_impact','trace_issued','get_lot','prepare_reallocation'])
        self.assertEqual(s['status'],'WAITING_CONFIRMATION')
        self.assertTrue({'ISSUED','OUTSTANDING','PLAN_AT_TRIAL'}<=self.codes(s))
    def test_release_and_stale_projection_keep_source_and_stop(self):
        r,s=self.run_case(ChoiceModel(),conflict='projection',intent='COMPARE')
        self.assertEqual(r.calls[:2],['get_lot','get_messages'])
        self.assertNotIn('prepare_comparison',r.calls)
        self.assertEqual(r.requests,0)
        self.assertIn('SOURCE_CONFLICT',self.codes(s,'unknown'))
    def test_changing_source_after_collection_prevents_preview(self):
        r,s=self.run_case(conflict='recheck')
        self.assertNotIn('prepare_reallocation',r.calls)
        self.assertIn('SOURCE_CHANGED',self.codes(s,'unknown'))
    def test_failed_trace_keeps_outstanding_and_does_not_invent_zero(self):
        r,s=self.run_case(fault='issued')
        self.assertEqual(r.calls.count('trace_issued'),1)
        self.assertIn('OUTSTANDING',self.codes(s))
        self.assertNotIn('ISSUED',self.codes(s))
        self.assertIn('MISSING_ISSUED',self.codes(s,'unknown'))
        self.assertNotIn('prepare_reallocation',r.calls)
    def test_missing_quantity_is_unknown(self):
        _,s=self.run_case(conflict='missing_qty')
        self.assertNotIn('OUTSTANDING',self.codes(s))
        self.assertIn('IMPACT_INVALID',self.codes(s,'unknown'))
    def test_conflicting_quantities_and_versions_block_preview(self):
        for case,code in [('quantity','ISSUED_CONFLICT'),('versions','IMPACT_VERSION')]:
            r,s=self.run_case(conflict=case)
            self.assertIn(code,self.codes(s,'unknown'))
            self.assertNotIn('prepare_reallocation',r.calls)
    def test_sample_is_not_treated_as_all_work_orders(self):
        _,s=self.run_case(sample=True)
        f=next(f for f in s['report']['facts'] if f['code']=='ISSUED')
        self.assertEqual(f['coverage'],'SAMPLE')
        self.assertIn('1/2',f['text'])
        self.assertEqual(f['sources'][0]['sourceLotVersion'],1)
        self.assertEqual(f['sources'][0]['id'],'E-issued')
    def test_expired_proposal_never_shows_confirmation(self):
        _,s=self.run_case(conflict='expiry')
        self.assertEqual(s['status'],'COMPLETED')
        self.assertNotIn('PLAN_AT_TRIAL',self.codes(s))
    def test_timeout_and_invalid_model_choose_bounded_fallback(self):
        for fault,protocol in [('timeout','UNCERTAIN_NO_AUTO_RETRY'),('invalid','INVALID_RULE_FALLBACK')]:
            model=ChoiceModel('sync',fault);r,s=self.run_case(model)
            self.assertEqual(s['decision']['protocol'],protocol)
            self.assertEqual(model.calls,1)
            self.assertIn('ISSUED',self.codes(s))
    def test_checkpoint_resume_does_not_repeat_model_or_read(self):
        r=EvidenceRuntime();m=ChoiceModel('sync');r.crash_at='assess'
        with self.assertRaises(RuntimeErrorResponse):Workflow(r,m).run()
        self.assertEqual(m.calls,1)
        s=Workflow(r,m).run()
        self.assertEqual(m.calls,1)
        self.assertEqual(r.calls.count('trace_issued'),1)
        self.assertEqual(s['status'],'WAITING_CONFIRMATION')
    def test_old_checkpoint_does_not_change_protocol_mid_generation(self):
        r=EvidenceRuntime(version=1);r.crash_at='impact'
        with self.assertRaises(RuntimeErrorResponse):Workflow(r,None).run()
        r.context['investigationVersion']=2
        s=Workflow(r,None).run()
        self.assertNotIn('investigationTrace',s)
        self.assertEqual(s['status'],'WAITING_CONFIRMATION')


if __name__=='__main__':unittest.main(verbosity=2)
