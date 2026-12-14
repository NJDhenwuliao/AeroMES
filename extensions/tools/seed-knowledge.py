"""Publish only explicit versioned DEMO Markdown fixtures via reviewed public APIs."""
import hashlib
import json
from pathlib import Path
import time
import urllib.request
import uuid
ROOT=Path(__file__).resolve().parents[1]

def request(path,token='',body=None):
    req=urllib.request.Request('http://127.0.0.1:5175'+path,headers={'Authorization':'Bearer '+token,'Content-Type':'application/json'},
        data=None if body is None else json.dumps(body,ensure_ascii=False).encode())
    with urllib.request.urlopen(req,timeout=45) as response:result=json.load(response)
    assert result.get('code')==0,(path,result)
    return result['data']

def main():
    token=request('/api/auth/login',body=dict(empNo='admin',password='123456'))['token']
    rows=request('/ext/knowledge',token)
    result=[]
    for path in sorted((ROOT/'knowledge').glob('KB-*.md')):
        content=path.read_text(encoding='utf-8');code=path.stem
        digest=hashlib.sha256(content.encode()).hexdigest()
        existing=next((r for r in rows if r['code']==code and r['label']=='demo-1.0'),None)
        if existing:
            assert existing['contentHash']==digest,'Demo content changed; create an explicit new version instead: '+code
            rev=existing['id']
        else:
            body=dict(requestId=str(uuid.uuid5(uuid.NAMESPACE_URL,'aeromes:v046:'+code+':draft')),code=code,title=content.splitlines()[0].lstrip('#').strip(),label='demo-1.0',filename=path.name,content=content,effectiveFrom='2026-11-14',effectiveUntil=None,
                roles=['ADMIN','SUPERVISOR','PLANNER','QC','TEAM_LEADER','WAREHOUSE','OPERATOR'],warehouses=[])
            rev=request('/ext/knowledge',token,body)['id']
        detail=request('/ext/knowledge/'+rev,token)
        if detail['status'] in ('DRAFT','INDEX_FAILED'):
            request('/ext/knowledge/'+rev+'/index',token,dict(requestId=str(uuid.uuid4()),version=detail['version'],reason='发布前建立演示资料索引'))
        deadline=time.monotonic()+115
        while detail['status'] in ('DRAFT','INDEXING','INDEX_FAILED'):
            time.sleep(.3);detail=request('/ext/knowledge/'+rev,token)
            assert detail['status']!='INDEX_FAILED',detail.get('message')
            assert time.monotonic()<deadline,'Index timeout'
        if detail['status']=='INDEXED':
            request('/ext/knowledge/'+rev+'/publish',token,dict(requestId=str(uuid.uuid5(uuid.NAMESPACE_URL,'aeromes:v046:'+code+':publish')),version=detail['version'],reason='已核对原文与演示标签、范围和生效日，发布演示资料'))
        final=request('/ext/knowledge/'+rev,token);assert final['status']=='PUBLISHED'
        result.append(dict(code=code,id=rev,contentHash=digest,chunks=len(final['chunks'])))
        print('PASS demo published',code,'chunks',len(final['chunks']),flush=True)
    (ROOT/'logs/knowledge-seed.json').write_text(json.dumps(dict(result='PASS',documents=result),ensure_ascii=False,indent=2),encoding='utf-8')
if __name__=='__main__':main()
