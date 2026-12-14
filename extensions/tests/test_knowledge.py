"""Knowledge chunk fidelity, protocol rejection and bounded retrieval recovery."""
import copy
import hashlib
import json
from pathlib import Path
import sys
import unittest
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'agent-service'))
from knowledge_local import chunks,terms
from knowledge_answer import parse_answer,explain,investigate,EXPLAIN_TOOL

DOC=dict(citationId='K-01234567-0123-4123-8123-012345678901',revisionId='REV',code='KB-FREEZE',label='1.0',title='演示冻结',section='处置',content='换批完成不解除原批次质量冻结，也不能据此关闭质量问题。',contentHash='HASH',documentHash='DOC-HASH',startOffset=0,endOffset=30,available=True)
STATE=dict(question='换批后能关闭质量问题吗',taskGoal='冻结影响核对',evidence={'lot':dict(evidenceId='E-lot',tool='get_lot',data=dict(frozen=True))})
def valid():return dict(status='ANSWER',clauses=[dict(kind='INTERPRETATION',text='供料承接与质量处置需分别核对。',citations=[DOC['citationId']],evidence=['E-lot'])],quotes=[dict(citationId=DOC['citationId'],quote='换批完成不解除原批次质量冻结')],nextQuery='')
def message(result):return {'tool_calls':[{'function':{'name':'explain_evidence','arguments':json.dumps(result,ensure_ascii=False)}}],'_usage':{'total_tokens':123}}
class Model:
    configured=True
    def __init__(self,result=None,error=False):self.result=result or valid();self.error=error;self.calls=0
    def chat(self,messages,tools):
        self.calls+=1
        if self.error:raise TimeoutError()
        return message(self.result)
class Runtime:
    def __init__(self):self.steps={};self.refs=[copy.deepcopy(DOC)];self.searches=[]
    def request(self,path,body):
        if path.endswith('/validate'):return {'references':copy.deepcopy(self.refs)}
        if path=='/model/begin':return self.steps.get(body['key'],{'status':'NEW'})
        if path=='/model/finish':self.steps[body['key']]=dict(status='UNCERTAIN' if body['uncertain'] else 'COMPLETED',result=body['result']);return self.steps[body['key']]
        raise AssertionError(path)
    def search(self,runtime,query,key):
        self.searches.append(key);return dict(results=copy.deepcopy(self.refs),query=query,method='TEST',catalogRevision=1,retrievedAt='TEST')
class KnowledgeTests(unittest.TestCase):
    def test_unicode_offsets_match_source_and_hash(self):
        text='# 测试😀\n冻结问题。\n\n## 已发去向\n已发料保留原来源。\n'
        for c in chunks(text):self.assertEqual(c['content'],text[c['start']:c['end']]);self.assertEqual(c['hash'],hashlib.sha256(c['content'].encode()).hexdigest())
    def test_long_section_bounded_without_losing_text(self):
        text='# 冻结\n'+('批次未发占用和已发去向分别跟进。'*100)
        rows=chunks(text);self.assertEqual(''.join(c['content'] for c in rows),text);self.assertTrue(all(len(c['content'])<=350 for c in rows))
    def test_headings_are_not_lost_or_assigned_previous_section(self):
        rows=chunks('# 标题\n正文\n## 新节\n内容');self.assertEqual(rows[-1]['section'],'新节');self.assertTrue(rows[-1]['content'].startswith('## 新节'))
    def test_empty_and_large_document_rejected(self):
        for t in ['', 'x'*40001]:
            with self.assertRaises(ValueError):chunks(t)
    def test_chinese_terms_are_segmented(self):
        result=terms('冻结批次未发占用，如何追溯已发材料');self.assertIn('冻结',result);self.assertIn('追溯',result);self.assertNotIn('如何',result)
    def test_terms_bound_and_escape_tsquery_symbols(self):
        result=terms("库存'); drop table abc; -- http://example.com",40);self.assertTrue(all("'" not in t and ':' not in t for t in result));self.assertLessEqual(len(result),40)
    def test_valid_quotes_and_business_refs_accepted(self):self.assertEqual(parse_answer(message(valid()),[DOC],['E-lot'])['status'],'ANSWER')
    def test_fabricated_quote_rejected(self):
        value=valid();value['quotes'][0]['quote']='允许自动解冻'
        with self.assertRaises(ValueError):parse_answer(message(value),[DOC],['E-lot'])
    def test_other_document_id_rejected(self):
        value=valid();value['quotes'][0]['citationId']='K-other'
        with self.assertRaises(ValueError):parse_answer(message(value),[DOC],['E-lot'])
    def test_unknown_business_reference_rejected(self):
        value=valid();value['clauses'][0]['evidence']=['E-fiction']
        with self.assertRaises(ValueError):parse_answer(message(value),[DOC],['E-lot'])
    def test_interpretation_without_quoted_support_rejected(self):
        value=valid();value['quotes']=[]
        with self.assertRaises(ValueError):parse_answer(message(value),[DOC],['E-lot'])
    def test_interpretation_without_business_fact_rejected(self):
        value=valid();value['clauses'][0]['evidence']=[]
        with self.assertRaises(ValueError):parse_answer(message(value),[DOC],['E-lot'])
    def test_gap_can_have_no_citation(self):
        value=dict(status='CLARIFY',clauses=[dict(kind='GAP',text='请说明需要核对哪项处置结论。',citations=[],evidence=[])],quotes=[],nextQuery='')
        self.assertEqual(parse_answer(message(value),[],[])['status'],'CLARIFY')
    def test_only_gap_cannot_claim_answer(self):
        value=valid();value['clauses'][0].update(kind='GAP',citations=[],evidence=[])
        with self.assertRaises(ValueError):parse_answer(message(value),[DOC],['E-lot'])
    def test_unconfirmed_action_claim_rejected(self):
        value=valid();value['clauses'][0]['text']='本系统已解冻，可以直接继续'
        with self.assertRaises(ValueError):parse_answer(message(value),[DOC],['E-lot'])
    def test_unknown_tool_rejected(self):
        value=message(valid());value['tool_calls'][0]['function']['name']='apply_inventory'
        with self.assertRaises(ValueError):parse_answer(value,[DOC],['E-lot'])
    def test_extra_fields_and_unbounded_queries_rejected(self):
        for update in [dict(sql='select'),dict(nextQuery='x'*161)]:
            value=valid();value.update(update)
            with self.assertRaises(ValueError):parse_answer(message(value),[DOC],['E-lot'])
    def test_no_documents_never_calls_provider(self):
        r=Runtime();m=Model();answer=explain(r,m,STATE,[],'answer_1');self.assertEqual(m.calls,0);self.assertEqual(answer['status'],'INSUFFICIENT')
    def test_uncertain_provider_not_repeated(self):
        r=Runtime();m=Model(error=True);explain(r,m,STATE,[DOC],'answer_1');answer=explain(r,m,STATE,[DOC],'answer_1');self.assertEqual(m.calls,1);self.assertEqual(answer['mode'],'rules')
    def test_saved_model_result_reused(self):
        r=Runtime();m=Model();explain(r,m,STATE,[DOC],'answer_1');explain(r,m,STATE,[DOC],'answer_1');self.assertEqual(m.calls,1)
    def test_valid_answer_ends_without_extra_retrieval(self):
        r=Runtime();m=Model()
        with patch('knowledge_answer.search',side_effect=r.search):answer=investigate(r,m,STATE)
        self.assertEqual(r.searches,['knowledge_1']);self.assertEqual(answer['protocol'],'VALID');self.assertEqual(len(answer['citations']),1)
    def test_specific_question_not_drowned_by_task_goal(self):
        r=Runtime();m=Model()
        with patch('knowledge_answer.search',side_effect=r.search) as call:investigate(r,m,STATE)
        self.assertEqual(call.call_args.args[1],STATE['question'])
    def test_retrieval_loop_is_bounded_to_two(self):
        r=Runtime();value=valid();value.update(status='INSUFFICIENT',nextQuery='解冻签认条件');m=Model(value)
        with patch('knowledge_answer.search',side_effect=r.search):answer=investigate(r,m,STATE)
        self.assertEqual(r.searches,['knowledge_1','knowledge_2']);self.assertEqual(m.calls,2)
    def test_revoked_reference_before_final_response_hides_answer(self):
        r=Runtime();m=Model();original=r.request;count=0
        def request(path,body):
            nonlocal count
            if path.endswith('/validate'):
                count+=1
                if count>=2:return {'references':[]}
            return original(path,body)
        r.request=request
        with patch('knowledge_answer.search',side_effect=r.search):answer=investigate(r,m,STATE)
        self.assertEqual(answer['status'],'INSUFFICIENT');self.assertNotIn('供料承接',json.dumps(answer,ensure_ascii=False))
    def test_injection_query_cannot_register_write_tools(self):
        self.assertEqual(EXPLAIN_TOOL[0]['function']['name'],'explain_evidence');self.assertNotIn('apply',json.dumps(EXPLAIN_TOOL))
if __name__=='__main__':unittest.main(verbosity=2)
