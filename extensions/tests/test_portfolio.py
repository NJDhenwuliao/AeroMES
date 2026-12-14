"""Synthetic shortlist decisions: no provider or local services required."""
import json
from pathlib import Path
import sys
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'agent-service'))
from portfolio_triage import choose

SNAP=dict(goal='先核对还没到的材料',evidence=[
    dict(ref='R1',priority=1,allowedActions=['TRACE_FROZEN','CHECK_SCHEDULE']),
    dict(ref='R2',priority=3,allowedActions=['CHECK_INBOUND','CHECK_REQUIREMENT'])])

class Provider:
    configured=True
    def __init__(self,args=None,name='choose_triage_focus',timeout=False):
        self.args=args;self.name=name;self.timeout=timeout;self.calls=0
    def chat(self,messages,tools):
        self.calls+=1
        if self.timeout:raise TimeoutError()
        return dict(tool_calls=[dict(function=dict(name=self.name,arguments=json.dumps(self.args)))])

class PortfolioTest(unittest.TestCase):
    def test_model_can_choose_lower_rank_for_explicit_inbound_goal(self):
        m=Provider(dict(focus='R2',action='CHECK_INBOUND'))
        self.assertEqual(choose(SNAP,m),dict(focus='R2',action='CHECK_INBOUND',mode='llm',protocol='VALID'))
        self.assertEqual(m.calls,1)
    def test_cross_row_action_and_unknown_reference_rejected(self):
        for args in (dict(focus='R1',action='CHECK_INBOUND'),dict(focus='R9',action='CHECK_INBOUND')):
            self.assertEqual(choose(SNAP,Provider(args))['protocol'],'INVALID_RULE_FALLBACK')
    def test_model_cannot_embed_actions_or_values_in_extra_fields(self):
        model=Provider(dict(focus='R2',action='CHECK_INBOUND',forecast='tomorrow'))
        self.assertEqual(choose(SNAP,model)['action'],'TRACE_FROZEN')
        self.assertEqual(choose(SNAP,Provider(dict(focus='R2',action='CHECK_INBOUND'),name='issue'))['protocol'],'INVALID_RULE_FALLBACK')
    def test_timeout_does_not_retry(self):
        m=Provider(timeout=True);d=choose(SNAP,m)
        self.assertEqual(d['protocol'],'UNCERTAIN_NO_AUTO_RETRY')
        self.assertEqual(m.calls,1)
    def test_rules_keep_top_business_rank(self):
        self.assertEqual(choose(SNAP,None),dict(focus='R1',action='TRACE_FROZEN',mode='rules',protocol='NOT_CONFIGURED'))

if __name__=='__main__':unittest.main(verbosity=2)
