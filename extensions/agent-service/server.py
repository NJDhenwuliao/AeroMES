"""Separate Python service. Opaque sessions are issued only after course login succeeds."""
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
import base64
import json
import os
from pathlib import Path
import re
import secrets
import threading
import time
import urllib.request
import urllib.error
import uuid
import io
from types import SimpleNamespace

from analysis import Model,analyze
from gateway import Gateway,ToolError,WorkOrderTools
from exception_analysis import analyze_exception
from supply_analysis import analyze_supply

ROOT=Path(__file__).resolve().parent
SESSIONS={};LOCK=threading.Lock();MODEL=Model()
CAPACITY=threading.BoundedSemaphore(2)
EXCEPTION_URL=os.environ.get('EXCEPTION_SERVICE_URL','http://127.0.0.1:8091')
if not re.fullmatch(r'http://127\.0\.0\.1:[0-9]+',EXCEPTION_URL):raise RuntimeError('EXCEPTION_SERVICE_URL must be fixed loopback URL')

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def output(self,status,body,content_type='application/json; charset=utf-8'):
        data=body if isinstance(body,bytes) else json.dumps(body,ensure_ascii=False).encode()
        self.send_response(status);self.send_header('Content-Type',content_type);self.send_header('Content-Length',str(len(data)))
        self.send_header('Cache-Control','no-store');self.send_header('X-Content-Type-Options','nosniff');self.send_header('X-Frame-Options','DENY')
        self.end_headers();self.wfile.write(data)
    def trusted_origin(self):
        allowed={f'127.0.0.1:{self.server.server_port}',f'localhost:{self.server.server_port}'}
        return self.headers.get('Host') in allowed and (not self.headers.get('Origin') or self.headers['Origin'] in {'http://'+v for v in allowed})
    def do_GET(self):
        if not self.trusted_origin():return self.output(403,{'error':'Origin not allowed'})
        if self.path=='/':return self.output(200,(ROOT/'index.html').read_bytes(),'text/html; charset=utf-8')
        if self.path=='/health':return self.output(200,{'status':'UP','version':'0.4.7','modelConfigured':MODEL.configured,'modelName':MODEL.name if MODEL.configured else None,'writesEnabled':False,'businessWritesEnabled':False,'workflowEnabled':True,'orchestrator':'LangGraph','checkpointAuthority':'Java/PostgreSQL'})
        return self.output(404,{'error':'Not found'})
    def do_POST(self):
        if not self.trusted_origin():return self.output(403,{'error':'Origin not allowed'})
        try:
            size=int(self.headers.get('Content-Length','0'))
            if size<=0 or size>8192:return self.output(400,{'error':'Request size invalid'})
            body=json.loads(self.rfile.read(size))
            if not isinstance(body,dict):return self.output(400,{'error':'JSON object required'})
            if self.path in ('/exception-analyze','/supply-analyze'):
                job=str(uuid.UUID(body.get('jobId','')))
                auth=self.headers.get('Authorization','')
                if not auth.startswith('Bearer '):return self.output(401,{'error':'Course identity required'})
                if not CAPACITY.acquire(blocking=False):return self.output(429,{'error':'Analysis capacity reached'})
                try:
                    supply=self.path=='/supply-analyze'
                    request=urllib.request.Request(EXCEPTION_URL+('/ext/supply-analyses/' if supply else '/ext/analyses/')+job+'/context',headers={'Authorization':auth})
                    try:
                        with urllib.request.urlopen(request,timeout=12) as response:
                            raw=response.read(262145)
                            if len(raw)>262144:raise ToolError('分析上下文超出限制')
                            context=json.loads(raw)
                    except urllib.error.HTTPError as error:return self.output(error.code,{'error':'Analysis context access denied or unavailable'})
                    if context.get('code')!=0:return self.output(403,{'error':'Analysis context unavailable'})
                    result=(analyze_supply if supply else analyze_exception)(context['data']['snapshot'],MODEL)
                    if supply:result['snapshotHash']=context['data']['snapshotHash']
                    return self.output(200,result)
                finally:CAPACITY.release()
            if self.path=='/session':
                username,password=body.get('username'),body.get('password')
                if not isinstance(username,str) or not isinstance(password,str) or len(username)>40 or len(password)>100:return self.output(400,{'error':'Credentials invalid'})
                user=Gateway().login(username,password)
                if not set(user['roles'])&{'ADMIN','SUPERVISOR','PLANNER','QC'}:raise ToolError('当前扩展只开放主管、计划员、QC和管理员',1003)
                token=user.pop('token')
                # Expiry is decoded only from the token returned by successful trusted Gateway login.
                claims=json.loads(base64.urlsafe_b64decode(token.split('.')[1]+'==='))
                session=secrets.token_urlsafe(32);expires=min(float(claims['exp']),time.time()+3600)
                with LOCK:
                    for key in list(SESSIONS):
                        if SESSIONS[key]['expires']<=time.time():SESSIONS.pop(key)
                    if len(SESSIONS)>=1000:return self.output(503,{'error':'Session capacity reached'})
                    SESSIONS[session]={'token':token,'identity':user,'expires':expires,'active':False,'lastRequest':0}
                return self.output(200,{'session':session,'user':user,'expires':expires})
            session=self.headers.get('Authorization','').removeprefix('Bearer ')
            with LOCK:record=SESSIONS.get(session)
            if not record or record['expires']<=time.time():raise ToolError('会话过期，请重新登录',1002)
            if self.path=='/logout':
                with LOCK:SESSIONS.pop(session,None)
                return self.output(200,{'ok':True})
            if self.path!='/analyze':return self.output(404,{'error':'Not found'})
            no,question=body.get('woNo',''),body.get('question','')
            if not isinstance(no,str) or not re.fullmatch(r'[A-Za-z0-9_-]{1,60}',no) or not isinstance(question,str) or len(question)>1000:return self.output(400,{'error':'工单号或问题格式不正确'})
            with LOCK:
                if record['active'] or time.time()-record['lastRequest']<2:return self.output(429,{'error':'请等待当前分析完成后再试'})
                record['active']=True;record['lastRequest']=time.time()
            if not CAPACITY.acquire(blocking=False):
                with LOCK:record['active']=False
                return self.output(429,{'error':'分析服务繁忙，请稍后重试'})
            try:
                tools=WorkOrderTools(Gateway(record['token']),record['identity'],no)
                tools.authorize()
                result=analyze(tools,question,MODEL)
                self.output(200,result)
            finally:
                CAPACITY.release()
                with LOCK:record['active']=False
        except ToolError as error:self.output(403 if error.code==1003 else 401 if error.code==1002 else 502,{'error':str(error)})
        except (ValueError,KeyError,TypeError):self.output(400,{'error':'请求或服务响应格式不正确'})
        except Exception:self.output(500,{'error':'分析失败，请稍后重试；没有执行生产写操作'})

def create_app():
    from fastapi import FastAPI, Request
    from starlette.responses import Response, JSONResponse
    from starlette.concurrency import run_in_threadpool
    from workflow import Runtime, Workflow, RuntimeErrorResponse
    app=FastAPI(docs_url=None,redoc_url=None,openapi_url=None)

    @app.post('/knowledge/index')
    async def knowledge_index(request:Request):
        from knowledge_local import index_revision
        try:
            size=int(request.headers.get('content-length','0'))
            if size<=0 or size>2048:raise ValueError()
            data=await request.json()
            if set(data)!={'revisionId','leaseId'}:raise ValueError()
            revision,lease=str(uuid.UUID(data['revisionId'])),str(uuid.UUID(data['leaseId']))
            capability=request.headers.get('authorization','')
            if not capability.startswith('Index ') or len(capability)>100:return JSONResponse({'error':'Index authorization required'},status_code=401)
        except (ValueError,TypeError,KeyError):return JSONResponse({'error':'Index request invalid'},status_code=400)
        if not CAPACITY.acquire(blocking=False):return JSONResponse({'error':'Capacity reached'},status_code=429)
        try:
            await run_in_threadpool(index_revision,EXCEPTION_URL,revision,lease,capability)
            return JSONResponse({'ok':True})
        except Exception:return JSONResponse({'error':'Index failed; publication unchanged'},status_code=503)
        finally:CAPACITY.release()

    @app.post('/workflow/run')
    async def workflow_run(request:Request):
        try:
            size=int(request.headers.get('content-length','0'))
            if size<=0 or size>2048:return JSONResponse({'error':'Request size invalid'},status_code=400)
            data=await request.json()
            if set(data)!={'runId','leaseId'}:raise ValueError()
            run_id,lease=str(uuid.UUID(data['runId'])),str(uuid.UUID(data['leaseId']))
            capability=request.headers.get('authorization','')
            if not capability.startswith('Run ') or len(capability)>100:return JSONResponse({'error':'Run authorization required'},status_code=401)
        except (ValueError,TypeError,KeyError):return JSONResponse({'error':'Workflow request invalid'},status_code=400)
        if not CAPACITY.acquire(blocking=False):return JSONResponse({'error':'Capacity reached'},status_code=429)
        try:
            await run_in_threadpool(Workflow(Runtime(EXCEPTION_URL,run_id,lease,capability),MODEL).run)
            return JSONResponse({'ok':True})
        except RuntimeErrorResponse as error:return JSONResponse({'error':'Workflow interrupted; durable checkpoints retained'},status_code=error.status)
        except Exception:return JSONResponse({'error':'Workflow interrupted; durable checkpoints retained'},status_code=500)
        finally:CAPACITY.release()

    @app.post('/portfolio/triage')
    async def portfolio_triage(request:Request):
        from portfolio_triage import context,choose
        try:
            if not 0<int(request.headers.get('content-length','0'))<=1024:raise ValueError()
            data=await request.json()
            if set(data)!={'runId'}:raise ValueError()
            run=str(uuid.UUID(data['runId']))
            cap=request.headers.get('authorization','')
            if not cap.startswith('Triage ') or len(cap)>100:
                return JSONResponse({'error':'Triage authorization required'},status_code=401)
        except (ValueError,TypeError,KeyError):
            return JSONResponse({'error':'Triage request invalid'},status_code=400)
        if not CAPACITY.acquire(blocking=False):return JSONResponse({'error':'Capacity reached'},status_code=429)
        try:
            def work():
                return choose(context(EXCEPTION_URL,run,cap),MODEL)
            return JSONResponse(await run_in_threadpool(work))
        except urllib.error.HTTPError as error:
            return JSONResponse({'error':'Context unavailable'},status_code=error.code)
        except Exception:
            return JSONResponse({'error':'Triage interrupted'},status_code=503)
        finally:CAPACITY.release()

    @app.post('/factory/run')
    async def factory_run(request:Request):
        from factory import Investigation,Runtime as FactoryRuntime
        try:
            if not 0<int(request.headers.get('content-length','0'))<=1024:raise ValueError()
            data=await request.json()
            if set(data)!={'inquiryId'}:raise ValueError()
            inquiry=str(uuid.UUID(data['inquiryId']))
            capability=request.headers.get('authorization','')
            if not re.fullmatch(r'Factory [0-9a-f-]{72}',capability):
                return JSONResponse({'error':'Factory authorization required'},status_code=401)
        except (ValueError,TypeError,KeyError):
            return JSONResponse({'error':'Request invalid'},status_code=400)
        if not CAPACITY.acquire(blocking=False):
            return JSONResponse({'error':'Capacity reached'},status_code=429)
        try:
            def work():
                return Investigation(FactoryRuntime(EXCEPTION_URL,inquiry,capability),MODEL).run()
            return JSONResponse(await run_in_threadpool(work))
        except urllib.error.HTTPError as error:
            return JSONResponse({'error':'Investigation unavailable'},status_code=error.code)
        except Exception:
            return JSONResponse({'error':'Investigation interrupted'},status_code=503)
        finally:
            CAPACITY.release()

    # Keep the reviewed V0.4.4 HTTP semantics, sessions and bounded diagnostics intact.
    @app.api_route('/{path:path}',methods=['GET','POST'])
    async def legacy(request:Request,path:str):
        size=int(request.headers.get('content-length','0'))
        if size<0 or size>8192:return JSONResponse({'error':'Request size invalid'},status_code=400)
        raw=await request.body()
        def dispatch():
            handler=object.__new__(Handler)
            handler.path=request.url.path;handler.command=request.method;handler.headers=request.headers
            handler.server=SimpleNamespace(server_port=int(os.environ.get('AGENT_PORT','8092')))
            handler.rfile=io.BytesIO(raw);reply=[]
            def output(status,body,content_type='application/json; charset=utf-8'):
                reply.append(Response(body if isinstance(body,bytes) else json.dumps(body,ensure_ascii=False).encode(),status_code=status,media_type=content_type,
                    headers={'Cache-Control':'no-store','X-Content-Type-Options':'nosniff','X-Frame-Options':'DENY'}))
            handler.output=output
            (handler.do_GET if request.method=='GET' else handler.do_POST)()
            return reply[0]
        return await run_in_threadpool(dispatch)
    return app


if __name__=='__main__':
    import uvicorn
    port=int(os.environ.get('AGENT_PORT','8092'))
    print(f'Agent workflow: http://127.0.0.1:{port}; modelConfigured={MODEL.configured}',flush=True)
    uvicorn.run(create_app(),host='127.0.0.1',port=port,access_log=False,log_level='warning',timeout_keep_alive=5)
