"""Socket-free tests for terminal proxy boundaries and extension HTTP routing."""
import importlib.util
import io
import json
from pathlib import Path
from types import SimpleNamespace
import unittest
from unittest.mock import patch

ROOT=Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('terminal_proxy',ROOT/'extensions/tools/serve_terminal.py')
proxy=importlib.util.module_from_spec(spec);spec.loader.exec_module(proxy)
ID='01234567-0123-4123-8123-012345678901'
class Response:
    status=200
    def __enter__(self):return self
    def __exit__(self,*args):pass
    def read(self,*args):return b'{"code":0,"data":{}}'
class ProxyTests(unittest.TestCase):
    def invoke(self,path,method='GET',headers=None,body=b''):
        handler=object.__new__(proxy.Handler)
        handler.path=path;handler.command=method;handler.server=SimpleNamespace(server_port=5175)
        handler.headers={'Host':'127.0.0.1:5175','Content-Length':str(len(body)),**(headers or {})}
        handler.rfile=io.BytesIO(body);handler.result=None
        def output(status,data,content_type='application/json; charset=utf-8'):handler.result=(status,data,content_type)
        handler.output=output;handler.handle_request();return handler.result
    def test_put_command_reaches_only_fixed_java_endpoint(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            status,_,_=self.invoke('/ext/terminal/commands/'+ID,'PUT',{'Authorization':'Bearer EXT-TEST'},b'{}')
            self.assertEqual(status,200)
            req=remote.call_args.args[0]
            self.assertEqual(req.full_url,'http://127.0.0.1:8091/ext/terminal/commands/'+ID)
            self.assertEqual(req.method,'PUT');self.assertEqual(req.get_header('Authorization'),'Bearer EXT-TEST')
    def test_known_extension_routes(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()):
            for path,method in [('/ext/exceptions','GET'),('/ext/terminal/commands/'+ID+'/reconcile','POST'),('/ext/exceptions/'+ID+'/actions','POST'),('/ext/terminal/commands/'+ID+'/analyses','POST'),('/ext/analyses/'+ID,'GET'),('/ext/analyses/'+ID+'/adopt','POST')]:
                self.assertEqual(self.invoke(path,method)[0],200)
    def test_unknown_or_wrong_method_routes_do_not_reach_network(self):
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path,method in [('/api/internal/any','GET'),('/api/auth/login','PUT'),('/ext/internal','POST'),('/ext/terminal/commands/'+ID+'/dispatch','GET'),('/ext/exceptions/'+ID+'/actions','PUT'),('/ext/terminal/commands/../../internal','PUT'),('/ext/analyses/'+ID+'/context','GET')]:
                self.assertEqual(self.invoke(path,method)[0],404,(path,method))
            remote.assert_not_called()
    def test_messaging_routes_are_explicit_and_cannot_publish_arbitrary_payloads(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            for path,method in [('/ext/supply-alerts','GET'),('/ext/messaging','GET'),('/ext/messaging/'+ID,'GET'),('/ext/messaging/'+ID+'/replay','POST'),('/ext/messaging/'+ID+'/archive','POST'),('/supply-api/messaging','GET'),('/supply-api/messaging/'+ID,'GET'),('/supply-api/messaging/'+ID+'/replay','POST')]:
                self.assertEqual(self.invoke(path,method)[0],200)
                expected='http://127.0.0.1:8094' if path.startswith('/supply-api/') else 'http://127.0.0.1:8091'
                self.assertEqual(remote.call_args.args[0].full_url,expected+path)
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path,method in [('/ext/messaging/publish','POST'),('/supply-api/messaging/'+ID+'/archive','POST'),('/ext/messaging/'+ID+'/replay','GET'),('/ext/messaging/'+ID+'/body','GET')]:
                self.assertEqual(self.invoke(path,method)[0],404)
            remote.assert_not_called()
    def test_supply_analysis_routes_do_not_expose_context_or_source_snapshot(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            for path,method in [('/ext/supply/lots/'+ID+'/analyses','GET'),('/ext/supply/lots/'+ID+'/analyses','POST'),('/ext/supply-analyses/'+ID,'GET'),('/ext/supply-analyses/'+ID+'/adopt','POST')]:
                self.assertEqual(self.invoke(path,method)[0],200)
                self.assertEqual(remote.call_args.args[0].full_url,'http://127.0.0.1:8091'+path)
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path in ['/ext/supply-analyses/'+ID+'/context','/supply-api/lots/'+ID+'/analysis-context']:
                self.assertEqual(self.invoke(path)[0],404)
            remote.assert_not_called()
    def test_reallocation_routes_only_expose_reviewed_commands(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            for path,method in [('/supply-api/reservations/'+ID+'/reallocation-proposals','GET'),('/supply-api/reservations/'+ID+'/reallocation-proposals','POST'),('/supply-api/reallocation-proposals/'+ID,'GET'),('/supply-api/reallocation-proposals/'+ID+'/apply','POST'),('/supply-api/reallocation-proposals/'+ID+'/cancel','POST'),('/ext/reservation-replacements?lotId='+ID,'GET')]:
                self.assertEqual(self.invoke(path,method)[0],200)
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path,method in [('/supply-api/reallocation-proposals/'+ID+'/apply','GET'),('/supply-api/reallocation-proposals/'+ID,'PUT'),('/supply-api/reallocation-proposals/'+ID+'/execute-sql','POST')]:
                self.assertEqual(self.invoke(path,method)[0],404)
            remote.assert_not_called()
    def test_untrusted_host_origin_and_oversized_body_denied(self):
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            self.assertEqual(self.invoke('/ext/exceptions',headers={'Host':'outside.example'})[0],403)
            self.assertEqual(self.invoke('/ext/exceptions',headers={'Origin':'https://outside.example'})[0],403)
            self.assertEqual(self.invoke('/ext/terminal/commands/'+ID,'PUT',{'Content-Length':'70000'})[0],413)
            remote.assert_not_called()
    def test_static_navigation_and_directory_traversal(self):
        self.assertEqual(self.invoke('/factory-agent')[0],200)
        self.assertEqual(self.invoke('/agent-tasks')[0],200)
        self.assertEqual(self.invoke('/supply-risks')[0],200)
        self.assertEqual(self.invoke('/exceptions')[0],200)
        self.assertEqual(self.invoke('/supply')[0],200)
        self.assertEqual(self.invoke('/%2e%2e/README.md')[0],404)
        self.assertEqual(self.invoke('/not-a-real-page')[0],404)
    def test_supply_routes_are_fixed_and_preserve_identity(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            self.assertEqual(self.invoke('/supply-api/reservations','POST',{'Authorization':'Bearer EXT-TEST'},b'{}')[0],200)
            req=remote.call_args.args[0]
            self.assertEqual(req.full_url,'http://127.0.0.1:8094/supply-api/reservations')
            self.assertEqual(req.get_header('Authorization'),'Bearer EXT-TEST')
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            self.assertEqual(self.invoke('/supply-api/internal/admin','POST')[0],404)
            self.assertEqual(self.invoke('/supply-api/lots/'+ID+'/inspect','GET')[0],404)
            remote.assert_not_called()
    def test_workflow_public_routes_exclude_runtime_and_source_tools(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            for path,method in [('/ext/agent-runs','GET'),('/ext/agent-runs','POST'),('/ext/agent-runs/'+ID,'GET'),('/ext/agent-runs/'+ID+'/resume','POST'),('/ext/agent-runs/'+ID+'/confirm','POST'),('/ext/agent-runs/'+ID+'/cancel','POST')]:
                self.assertEqual(self.invoke(path,method)[0],200)
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path,method in [('/agent-runtime/'+ID,'POST'),('/ext/agent-runs/'+ID+'/tool','POST'),('/supply-api/workflow/lots/'+ID+'/state','GET')]:
                self.assertIn(self.invoke(path,method)[0],(404,405))
            remote.assert_not_called()
    def test_comparison_routes_are_explicit_without_inventory_shortcuts(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()):
            for path,method in [('/supply-api/reservations/'+ID+'/reallocation-comparisons','POST'),('/supply-api/reallocation-comparisons/'+ID,'GET'),('/ext/agent-runs/'+ID+'/select-plan','POST')]:
                self.assertEqual(self.invoke(path,method)[0],200)
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path,method in [('/supply-api/reallocation-comparisons/'+ID+'/apply','POST'),('/ext/agent-runs/'+ID+'/select-plan','GET'),('/ext/agent-runs/'+ID+'/auto-apply','POST')]:
                self.assertEqual(self.invoke(path,method)[0],404)
            remote.assert_not_called()
    def test_risk_routes_only_list_and_start_user_workflows(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            for path,method in [('/ext/supply-risks','GET'),('/ext/supply-risks/'+ID+'/agent-runs','POST')]:
                self.assertEqual(self.invoke(path,method)[0],200)
            self.assertEqual(remote.call_args.args[0].full_url,'http://127.0.0.1:8091/ext/supply-risks/'+ID+'/agent-runs')
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path,method in [('/ext/supply-risks','POST'),('/ext/supply-risks/'+ID+'/agent-runs','GET'),('/ext/supply-risks/'+ID+'/close','POST'),('/ext/supply-risks/'+ID+'/apply','POST')]:
                self.assertEqual(self.invoke(path,method)[0],404)
            remote.assert_not_called()
    def test_portfolio_routes_keep_model_and_private_tools_off_the_browser_proxy(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            for path,method in [('/ext/supply-portfolio','GET'),('/ext/portfolio-runs','POST'),('/ext/portfolio-runs','GET'),('/ext/portfolio-runs/'+ID,'GET')]:
                self.assertEqual(self.invoke(path,method)[0],200)
            self.assertEqual(remote.call_args.args[0].full_url,'http://127.0.0.1:8091/ext/portfolio-runs/'+ID)
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path,method in [('/portfolio-runtime/'+ID,'GET'),('/portfolio/triage','POST'),('/supply-api/workflow/portfolio','GET'),('/ext/portfolio-runs/'+ID+'/apply','POST')]:
                self.assertIn(self.invoke(path,method)[0],(404,405))
            remote.assert_not_called()
    def test_knowledge_routes_do_not_expose_index_runtime_or_search_vectors(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()):
            for path,method in [('/ext/knowledge','GET'),('/ext/knowledge','POST'),('/ext/knowledge/'+ID,'GET'),('/ext/knowledge/'+ID+'/index','POST'),('/ext/knowledge/'+ID+'/publish','POST'),('/ext/knowledge/'+ID+'/withdraw','POST'),('/ext/knowledge/'+ID+'/scope','POST'),('/ext/knowledge/references','POST'),('/ext/agent-runs/'+ID+'/questions','POST')]:
                self.assertEqual(self.invoke(path,method)[0],200)
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path in ['/ext/knowledge/search','/ext/knowledge/'+ID+'/embedding','/knowledge-runtime/'+ID,'/ext/agent-runs/'+ID+'/knowledge/search']:
                self.assertIn(self.invoke(path)[0],(404,405))
            remote.assert_not_called()

    def test_factory_inquiry_routes_exclude_runtime_and_business_actions(self):
        with patch.object(proxy.urllib.request,'urlopen',return_value=Response()) as remote:
            self.assertEqual(self.invoke('/ext/factory-inquiries','POST')[0],200)
            self.assertEqual(self.invoke('/ext/factory-inquiries/'+ID)[0],200)
            self.assertEqual(remote.call_args.args[0].full_url,'http://127.0.0.1:8091/ext/factory-inquiries/'+ID)
        with patch.object(proxy.urllib.request,'urlopen') as remote:
            for path in ['/factory-runtime/'+ID+'/tool','/factory/run','/ext/factory-inquiries/'+ID+'/confirm']:
                self.assertIn(self.invoke(path,'POST')[0],(404,405))
            remote.assert_not_called()
if __name__=='__main__':unittest.main(verbosity=2)
