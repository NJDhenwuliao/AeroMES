"""Loopback-only static terminal and fixed-route Gateway proxy. No database access."""
import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import mimetypes
from pathlib import Path
import re
import urllib.error
import urllib.parse
import urllib.request

ROOT=Path(__file__).resolve().parents[1]/'terminal-web'/'dist'
GET_ROUTES = [r'/order/work-order/page',r'/order/work-order/[A-Za-z0-9_-]{1,60}',
              r'/process/operation',r'/process/report/page',r'/labor/assignment/page']
POST_ROUTES = [r'/auth/login',r'/process/report',r'/process/operation/start']
COMMAND=r'/ext/terminal/commands/[0-9a-fA-F-]{36}'
CASE=r'/ext/exceptions/[0-9a-fA-F-]{36}'
ANALYSIS=r'/ext/analyses/[0-9a-fA-F-]{36}'
EXT_ROUTES={'GET':[r'/ext/terminal/commands',COMMAND,r'/ext/exceptions',CASE,ANALYSIS,r'/ext/supply-alerts',r'/ext/messaging',r'/ext/messaging/[0-9a-fA-F-]{36}'],
            'PUT':[COMMAND], 'POST':[COMMAND+r'/(dispatch|reconcile|abandon|analyses)',CASE+r'/actions',ANALYSIS+r'/adopt',r'/ext/messaging/[0-9a-fA-F-]{36}/(replay|archive)']}
EXT_ROUTES['GET'] += [r'/ext/supply/lots/[0-9a-fA-F-]{36}/analyses',r'/ext/supply-analyses/[0-9a-fA-F-]{36}']
EXT_ROUTES['POST'] += [r'/ext/supply/lots/[0-9a-fA-F-]{36}/analyses',r'/ext/supply-analyses/[0-9a-fA-F-]{36}/adopt']
SUPPLY_ID=r'[0-9a-fA-F-]{36}'
SUPPLY_ROUTES={'GET':[r'/supply-api/(warehouses|materials|dashboard|reconcile|requirements|plans|lots|reservations|alerts)',r'/supply-api/(commands|requirements|plans|lots|reservations)/'+SUPPLY_ID,r'/supply-api/lots/'+SUPPLY_ID+r'/trace',r'/supply-api/trace/work-orders/[A-Za-z0-9_-]{1,60}'],
 'POST':[r'/supply-api/(materials|requirements|plans|reservations)',r'/supply-api/requirements/'+SUPPLY_ID+r'/approve',r'/supply-api/plans/'+SUPPLY_ID+r'/(approve|receipts)',r'/supply-api/lots/'+SUPPLY_ID+r'/(inspect|freeze|unfreeze)',r'/supply-api/reservations/'+SUPPLY_ID+r'/(confirm|cancel|issues)']}
SUPPLY_ROUTES['GET'] += [r'/supply-api/messaging',r'/supply-api/messaging/'+SUPPLY_ID]
SUPPLY_ROUTES['POST'] += [r'/supply-api/messaging/'+SUPPLY_ID+r'/replay']
SUPPLY_ROUTES['GET'] += [r'/supply-api/reallocation-comparisons/'+SUPPLY_ID]
SUPPLY_ROUTES['POST'] += [r'/supply-api/reservations/'+SUPPLY_ID+r'/reallocation-comparisons']
SUPPLY_ROUTES['GET'] += [r'/supply-api/reservations/'+SUPPLY_ID+r'/reallocation-proposals',r'/supply-api/reallocation-proposals/'+SUPPLY_ID]
SUPPLY_ROUTES['POST'] += [r'/supply-api/reservations/'+SUPPLY_ID+r'/reallocation-proposals',r'/supply-api/reallocation-proposals/'+SUPPLY_ID+r'/(apply|cancel)']
EXT_ROUTES['GET'] += [r'/ext/reservation-replacements']
RUN=r'/ext/agent-runs/[0-9a-fA-F-]{36}'
EXT_ROUTES['GET'] += [r'/ext/agent-runs',RUN,RUN+r'/events']
EXT_ROUTES['POST'] += [r'/ext/agent-runs',RUN+r'/(resume|cancel|confirm|questions|select-plan)']
EXT_ROUTES['GET'] += [r'/ext/supply-risks']
EXT_ROUTES['POST'] += [r'/ext/supply-risks/'+SUPPLY_ID+r'/agent-runs']
EXT_ROUTES['GET'] += [r'/ext/supply-portfolio',r'/ext/portfolio-runs',r'/ext/portfolio-runs/'+SUPPLY_ID]
EXT_ROUTES['POST'] += [r'/ext/portfolio-runs']
EXT_ROUTES['GET'] += [r'/ext/factory-inquiries',r'/ext/factory-inquiries/'+SUPPLY_ID]
EXT_ROUTES['POST'] += [r'/ext/factory-inquiries']
EXT_ROUTES['POST'] += [r'/ext/factory-recovery']
KB=r'/ext/knowledge/[0-9a-fA-F-]{36}'
EXT_ROUTES['GET'] += [r'/ext/knowledge',KB]
EXT_ROUTES['POST'] += [r'/ext/knowledge',r'/ext/knowledge/(references|retrieval-check)',KB+r'/(index|publish|withdraw|scope)']

class Handler(BaseHTTPRequestHandler):
    def log_message(self,fmt,*args): pass # Never log Authorization, credentials or command payloads.
    def output(self,status,data,content_type='application/json; charset=utf-8'):
        self.send_response(status)
        self.send_header('Content-Type',content_type)
        self.send_header('Content-Length',str(len(data)))
        self.send_header('Cache-Control','no-store' if content_type.startswith('application/json') or self.path=='/sw.js' else 'no-cache')
        self.send_header('X-Content-Type-Options','nosniff')
        self.send_header('X-Frame-Options','DENY')
        self.end_headers()
        try:self.wfile.write(data)
        except (ConnectionError,OSError):self.close_connection=True
    def handle_request(self):
        host=self.headers.get('Host','')
        allowed={f'127.0.0.1:{self.server.server_port}',f'localhost:{self.server.server_port}'}
        origin=self.headers.get('Origin')
        if host not in allowed or origin and origin not in {'http://'+h for h in allowed}:
            return self.output(403,b'{"code":1003,"msg":"Origin not allowed"}')
        parsed=urllib.parse.urlsplit(self.path)
        if parsed.path.startswith(('/api/','/ext/','/supply-api/')):
            extension=parsed.path.startswith('/ext/')
            supply=parsed.path.startswith('/supply-api/')
            route=parsed.path if extension or supply else parsed.path[4:]
            routes=SUPPLY_ROUTES.get(self.command,[]) if supply else EXT_ROUTES.get(self.command,[]) if extension else GET_ROUTES if self.command=='GET' else POST_ROUTES if self.command=='POST' else []
            if not any(re.fullmatch(pattern,route) for pattern in routes):
                return self.output(404,b'{"code":1004,"msg":"Extension route not available"}')
            try: length=int(self.headers.get('Content-Length','0'))
            except ValueError:return self.output(400,b'{"code":1001}')
            maximum=262144 if route=='/ext/knowledge' and self.command=='POST' else 65536
            if length<0 or length>maximum:return self.output(413,b'{"code":1001,"msg":"Request too large"}')
            body=self.rfile.read(length) if self.command in ('POST','PUT') else None
            headers={'Content-Type':'application/json; charset=utf-8'}
            if self.headers.get('Authorization'):headers['Authorization']=self.headers['Authorization']
            base='http://127.0.0.1:8094' if supply else 'http://127.0.0.1:8091' if extension else 'http://127.0.0.1:8080/api'
            req=urllib.request.Request(base+route+('?' + parsed.query if parsed.query else ''),data=body,method=self.command,headers=headers)
            try:
                with urllib.request.urlopen(req,timeout=55 if extension else 12) as res:
                    if extension and re.fullmatch(RUN+r'/events',route):
                        return self.stream_events(res)
                    return self.output(res.status,res.read(16*1024*1024))
            except urllib.error.HTTPError as error:return self.output(error.code,error.read(1024*1024))
            except (urllib.error.URLError,TimeoutError):return self.output(502,b'{"code":5000,"msg":"Gateway unavailable; retry original command"}')
        if self.command!='GET':return self.output(405,b'{"code":1006}')
        target=(ROOT/urllib.parse.unquote(parsed.path).lstrip('/')).resolve()
        if parsed.path in ('/','/exceptions','/supply','/agent-tasks','/knowledge','/supply-risks','/supply-portfolio','/factory-agent'):target=ROOT/'index.html'
        if not target.is_relative_to(ROOT.resolve()) or not target.is_file():return self.output(404,b'Not found','text/plain')
        return self.output(200,target.read_bytes(),mimetypes.guess_type(target)[0] or 'application/octet-stream')
    def do_GET(self):self.handle_request()
    def do_POST(self):self.handle_request()
    def do_PUT(self):self.handle_request()
    def stream_events(self,res):
        self.send_response(200)
        self.send_header('Content-Type','text/event-stream; charset=utf-8')
        self.send_header('Cache-Control','no-store')
        self.send_header('X-Content-Type-Options','nosniff')
        self.send_header('Connection','close')
        self.end_headers();self.close_connection=True
        try:
            while True:
                chunk=res.read1(8192)
                if not chunk:break
                self.wfile.write(chunk);self.wfile.flush()
        except (OSError,TimeoutError):pass # Client reconnects with its last durable event ID.

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--port',type=int,default=5175);args=parser.parse_args()
    if not (ROOT/'index.html').is_file():raise SystemExit('Build extensions/terminal-web first')
    server=ThreadingHTTPServer(('127.0.0.1',args.port),Handler)
    print(f'Extension terminal: http://127.0.0.1:{args.port} (course Gateway:8080)',flush=True)
    try:server.serve_forever()
    except KeyboardInterrupt:pass
    finally:server.server_close()
