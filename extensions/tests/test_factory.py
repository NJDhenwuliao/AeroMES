import json
from pathlib import Path
import sys
import time
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'agent-service'))
from factory import Investigation
from factory_answer import conversation_answer
from factory_findings import remaining_processing_hours
from factory_metrics import parse_question

WO='WO-2026-11-0193'
LOT='473e72f2-446b-4f16-b768-58a11cdf7698'

class Runtime:
    def __init__(self, question, **context):
        self.context={'question':question,'date':'2026-11-22',**context}
        self.calls=[]
    def request(self):
        return self.context
    def tool(self, name, args):
        self.calls.append((name,args))
        data={'records':[],'truncated':False}
        if name=='order': data={'woNo':args['wo'],'doneQty':3,'planQty':7,'status':'投产中'}
        if name=='supply_risk': data={'records':[{'frozenLotId':LOT,'uncoveredQty':'3.00','unit':'kg'}]}
        if name=='operations': data={'records':[{'opSeq':1,'revision':7,'status':'加工中'}]}
        if name=='progress': data={'records':[{'opSeq':1,'revision':6,'status':'加工中'}]}
        if name=='sync_check': data={'opSeq':args['opSeq'],'executionRevision':7,'projectionRevision':6}
        if name=='reports' and len(args)>1: data={'records':[],'total':0,'page':args.get('page',1),'unknownShift':1}
        if name=='lot': data={'id':LOT,'frozen':True,'issues':{'records':[{'woNo':WO}]},
                              'reservations':{'records':[{'woNo':WO,'remainingQty':'3.0000'}]}}
        if name=='lot_impact': data={'supplierLot':'B-1','total':1,'started':1,'notStarted':0,'unknown':0,
                                     'records':[{'woNo':WO,'startState':'STARTED'}]}
        if name=='find_order': data={'records':[{'woNo':WO,'workshop':'W03'},
                                    {'woNo':WO+'0','workshop':'W03'}],'truncated':False}
        if name=='analytics': data={'spec':args,'groups':[],'total':{'value':None,'numerator':0,'denominator':0,'excluded':0}}
        return {'id':f'E{len(self.calls)}','status':'ok','tool':name,'arguments':args,'data':data}

class Model:
    configured=True
    def __init__(self, responses):
        self.responses=iter(responses)
    def chat(self, messages, tools):
        item=next(self.responses)
        return {'tool_calls':[{'function':{'name':tools[0]['function']['name'],'arguments':json.dumps(item)}}]}


BLOCKED_QUESTION = f'{WO} 第20道工序迟迟没开工，为什么？'
RESOURCE_ARGS = {'wo': WO, 'code': 'EQ-20', 'kind': '设备',
                 'start': '2026-11-22 14:00:00', 'end': '2026-11-22 16:00:00'}


class BlockedOrderRuntime(Runtime):
    def __init__(self, question=BLOCKED_QUESTION, *, assignments=None, truncated=False, **context):
        super().__init__(question, **{'manager': True, **context})
        self.assignments = [{'woNo': WO, 'opSeq': 20, 'status': '已派工',
                             'planStart': '2026-11-22T14:00:00', 'planEnd': '2026-11-22 16:00:00'}] if assignments is None else assignments
        self.truncated = truncated

    def tool(self, name, args):
        evidence = super().tool(name, args)
        if name == 'order':
            evidence['data']['currentOpSeq'] = 20
        if name in ('operations', 'progress'):
            evidence['data'] = {'records': [
                {'woNo': WO, 'opSeq': 20, 'revision': 6, 'status': '待开工', 'equipmentCode': 'EQ-20'},
                {'woNo': WO, 'opSeq': 30, 'revision': 6, 'status': '待开工', 'equipmentCode': 'EQ-30'},
            ]}
        if name == 'assignments':
            evidence['data'] = {'records': self.assignments, 'truncated': self.truncated}
        if name == 'resource':
            evidence['data'] = {'resourceCode': args['code'], 'resourceType': args['kind'],
                                'start': args['start'], 'end': args['end'], 'conflict': True}
        return evidence


class PlanningModel:
    configured = True

    def __init__(self, *goals, follow=None):
        self.follow = {'goals': list(goals)} if follow is None else follow
        self.calls = []

    def chat(self, messages, tools):
        name = tools[0]['function']['name']
        self.calls.append((name, json.loads(messages[-1]['content'])))
        responses = {
            'plan_inquiry': {'groups': ['progress'], 'entity_type': 'none', 'entity_text': ''},
            'plan_follow_up': self.follow,
            'choose_next_check': {'tool': 'stop'},
        }
        return {'tool_calls': [{'function': {'name': name, 'arguments': json.dumps(responses.get(name, {}))}}]}


class FactoryTest(unittest.TestCase):
    def test_answer_checks_cited_identifiers_and_numbers(self):
        evidence = [{'id': 'E1', 'tool': 'order', 'status': 'ok',
                     'data': {'woNo': WO, 'doneQty': 3, 'planQty': 7, 'planEndDate': '2026-11-20'}},
                    {'id': 'E2', 'tool': 'order', 'status': 'ok',
                     'data': {'woNo': 'WO-2026-11-0194', 'doneQty': 5}}]
        findings = [{'kind': 'fact', 'text': '已确认 3 件成品。', 'refs': ['E1']}]
        valid = f'工单{WO}已经确认了3件成品，计划完工日是2026-11-20。'
        for text, refs, expected in [(valid, ['E1'], 'model'),
                                     (valid.replace('2026-11-20', '11月20日'), ['E1'], 'model'),
                                     (valid.replace('2026-11-20', '2026年11月21日'), ['E1'], 'rules'),
                                     (valid.replace('3件', '5件'), ['E1'], 'rules'),
                                     (valid.replace(WO, 'WO-2026-11-03'), ['E1'], 'rules'),
                                     (valid.replace('11-20', '11-21'), ['E1'], 'rules'),
                                     (valid, ['E9'], 'rules')]:
            with self.subTest(text=text, refs=refs):
                model = Model([{'paragraphs': [{'text': text, 'refs': refs}]}] * 2)
                result, usage = conversation_answer(model, '工单怎么样？', findings, evidence, [], [], time.monotonic()+60)
                self.assertEqual(usage['calls'], 1 if expected == 'model' else 2)
                self.assertEqual(result['mode'], expected)
                self.assertEqual(result['paragraphs'][0]['text'], text if expected == 'model' else findings[0]['text'])

    def test_metric_context_and_backend_plan_from_a_paraphrase(self):
        runtime=Runtime('上月哪台机子干活最多？')
        intent={'metric':'reported_qty','dimensions':['equipment'],'sort':'desc','filters':{}}
        model=Model([{'groups':['unsupported'],'entity_type':'none','entity_text':'','analysis':intent}])
        result=Investigation(runtime,model).run()
        spec=result['focus']['analysis']
        self.assertEqual(runtime.calls,[('analytics',spec)])
        self.assertEqual((spec['start'],spec['end']),('2026-10','2026-10'))
        self.assertEqual(spec['dimensions'],['equipment'])
        new,problem=parse_question('再按车间和设备拆开看',['2026-11'],spec)
        self.assertIsNone(problem)
        self.assertEqual(new['dimensions'],['workshop','equipment'])
        self.assertEqual(new['start'],'2026-10')
        same_period,problem=parse_question('同期按设备统计一次通过率',['2026-11'],spec)
        self.assertIsNone(problem)
        self.assertEqual(same_period['metric'],'first_pass_rate')
        self.assertEqual((same_period['start'],same_period['end']),('2026-10','2026-10'))

    def test_effort_estimate_requires_complete_evidence_and_known_units(self):
        operation={'planQty':7,'doneQty':3,'stdHours':'1.25','hourUnit':'h/件'}
        self.assertEqual(remaining_processing_hours({'records':[operation]}),5)
        self.assertIsNone(remaining_processing_hours({'records':[operation],'truncated':True}))
        self.assertIsNone(remaining_processing_hours({'records':[dict(operation,hourUnit='h/炉')]}))

    def test_rule_covers_cross_service_facts_and_precise_decimal(self):
        runtime=Runtime(f'{WO} 报工后看板没更新，冻料有影响吗？')
        result=Investigation(runtime,None).run()
        self.assertTrue({'operations','progress','reports','feeding','supply_risk','lot'}<={n for n,_ in runtime.calls})
        self.assertEqual(result['focus'],{'wo':WO,'lotId':LOT})
        self.assertTrue(any('版本差' in f['text'] for f in result['findings']))
        self.assertIn(('sync_check', {'wo':WO,'opSeq':1}),runtime.calls)
        self.assertGreaterEqual(result['metrics']['followRounds'],2)
        self.assertTrue(any('未发预留' in f['text'] and WO in f['text'] for f in result['findings']))
        self.assertTrue(all(set(f['refs'])<=set(result['evidenceOrder']) for f in result['findings']))

    def test_same_inputs_and_tools_model_adds_semantic_route(self):
        question='那一行一直原地踏步，班上其实干过活了。'
        rules=Runtime(question,previous={'wo':WO})
        llm=Runtime(question,previous={'wo':WO})
        baseline=Investigation(rules,None).run()
        planned=Investigation(llm,Model([{'groups':['progress'],'entity_type':'none','entity_text':''}])).run()
        self.assertEqual(baseline['metrics']['toolCalls'],0)
        self.assertEqual(planned['mode'],'model')
        self.assertIn(('sync_check',{'wo':WO,'opSeq':1}),llm.calls)
        self.assertIn(('labor',{'wo':WO}),llm.calls)

    def test_ambiguous_candidate_selects_original_query(self):
        a=Runtime('193 工单进度怎么样')
        ambiguous=Investigation(a,None).run()
        self.assertEqual(len(ambiguous['candidates']),2)
        self.assertEqual([name for name,_ in a.calls],['find_order'])
        b=Runtime(a.context['question'],workOrder=WO)
        selected=Investigation(b,None).run()
        self.assertEqual(selected['focus'],{'wo':WO})

    def test_follow_lot_counts_the_complete_authorized_order_set(self):
        runtime=Runtime('这些工单哪些已经开工？',previous={'lotId':LOT})
        result=Investigation(runtime,None).run()
        self.assertIn(('lot',{'id':LOT}),runtime.calls)
        self.assertIn(('lot_impact',{'id':LOT}),runtime.calls)
        self.assertTrue(any('已开工 1 张' in f['text'] for f in result['findings']))

    def test_report_followup_changes_shift_and_keeps_date_and_operation(self):
        focus={'wo':WO,'reportFilters':{'date':'2026-11-21','opSeq':20,'shift':'夜班'}}
        runtime=Runtime('那白班呢？',previous=focus,memory=[{'groups':['progress'],'focus':focus}])
        result=Investigation(runtime,None).run()
        self.assertIn(('reports',{'wo':WO,'date':'2026-11-21','opSeq':20,'shift':'白班'}),runtime.calls)
        self.assertTrue(any('班次无法核实' in f['text'] for f in result['findings']))

    def test_lot_anaphora_is_not_searched_as_a_supplier_code(self):
        runtime=Runtime('刚才的批次还影响谁？查实际发料去向。',previous={'wo':WO,'lotId':LOT})
        model=Model([{'groups':['trace'],'entity_type':'lot','entity_text':'刚才的批次'}])
        result=Investigation(runtime,model).run()
        self.assertEqual(result['focus'],{'lotId':LOT})
        self.assertEqual([name for name,_ in runtime.calls],['lot'])

    def test_invalid_model_response_does_not_override_backend_scope(self):
        runtime=Runtime(f'{WO} 报工后为什么没同步')
        broken=Model([{'groups':['progress'],'entity_type':'order','entity_text':'WO-NOT-IN-REQUEST'},
                      {'goals':['apply']}])
        result=Investigation(runtime,broken).run()
        self.assertEqual(result['mode'],'rules')
        self.assertGreaterEqual(result['metrics']['fallbacks'],2)
        self.assertTrue(all(args.get('wo')==WO for _,args in runtime.calls))

    def test_new_goal_binds_resource_using_same_operation_assignment(self):
        runtime = BlockedOrderRuntime()
        model = PlanningModel('check_resource_overlap')
        result = Investigation(runtime, model).run()
        self.assertEqual(result['groups'], ['progress'])
        self.assertEqual(runtime.calls[-2:], [('assignments', {'wo': WO}), ('resource', RESOURCE_ARGS)])
        prompts = [payload for name, payload in model.calls if name == 'plan_follow_up']
        self.assertEqual(len(prompts), 1)
        self.assertIn('check_resource_overlap', prompts[0]['supportedGoals'])
        self.assertTrue(any(s['tool'] == 'operations' for s in prompts[0]['sources']))
        check = next(step for step in result['steps'] if step['tool'] == 'resource')
        self.assertIn('模型提出', check['reason'])
        self.assertTrue(any('存在占用冲突' in finding['text'] and check['ref'] in finding['refs']
                            for finding in result['findings']))

    def test_user_time_takes_precedence_and_avoids_assignment_query(self):
        runtime = BlockedOrderRuntime(f'{BLOCKED_QUESTION} 查11月23日 09:00 到 10:00。')
        Investigation(runtime, PlanningModel('check_resource_overlap')).run()
        self.assertIn(('resource', dict(RESOURCE_ARGS, start='2026-11-23 09:00:00',
                                       end='2026-11-23 10:00:00')), runtime.calls)
        self.assertNotIn('assignments', {name for name, _ in runtime.calls})

    def test_incomplete_or_ambiguous_windows_do_not_query_resource(self):
        valid = BlockedOrderRuntime().assignments[0]
        cases = [
            {'assignments': [dict(valid, opSeq=30), dict(valid, status='已取消')]},
            {'assignments': [valid, dict(valid, planEnd='2026-11-22 17:00:00')]},
            {'truncated': True},
            {'question': f'{BLOCKED_QUESTION} 17:00 到 14:00。'},
        ]
        for kwargs in cases:
            with self.subTest(kwargs=kwargs):
                runtime = BlockedOrderRuntime(**kwargs)
                result = Investigation(runtime, PlanningModel('check_resource_overlap')).run()
                self.assertNotIn('resource', {name for name, _ in runtime.calls})
                self.assertTrue(any('时段' in text for text in result['missing']))

    def test_model_goals_do_not_add_permissions_or_accept_raw_parameters(self):
        cases = [
            (BlockedOrderRuntime(manager=False), PlanningModel('check_resource_overlap')),
            (BlockedOrderRuntime(personal=True, manager=False),
             PlanningModel('check_resource_overlap', 'check_material_readiness')),
            (BlockedOrderRuntime(), PlanningModel(follow={'goals': ['check_resource_overlap'], 'wo': 'WO-OTHER'})),
            (BlockedOrderRuntime(), PlanningModel('check_inspection', 'check_inspection')),
        ]
        for runtime, model in cases:
            with self.subTest(follow=model.follow):
                result = Investigation(runtime, model).run()
                self.assertGreaterEqual(result['metrics']['fallbacks'], 1)
                self.assertTrue({'resource', 'feeding', 'inspection'}.isdisjoint(name for name, _ in runtime.calls))
                self.assertTrue(all(args.get('wo') == WO for _, args in runtime.calls))

    def test_confirmed_projection_lag_is_checked_even_when_model_stops(self):
        runtime = Runtime(f'{WO} 报工后为什么没同步')
        result = Investigation(runtime, PlanningModel()).run()
        self.assertEqual(sum(name == 'sync_check' for name, _ in runtime.calls), 1)
        self.assertEqual(result['nextCheck'], {'tool': 'sync_check', 'mode': 'rules'})

    def test_expanded_goals_work_together_without_duplicate_tool_queries(self):
        runtime = BlockedOrderRuntime()
        result = Investigation(runtime, PlanningModel('check_material_readiness', 'check_inspection')).run()
        self.assertEqual(runtime.calls.count(('feeding', {'wo': WO})), 1)
        self.assertEqual(runtime.calls.count(('inspection', {'wo': WO})), 1)
        self.assertTrue(all(set(f['refs']) <= set(result['evidenceOrder']) for f in result['findings']))

if __name__=='__main__':
    unittest.main()
