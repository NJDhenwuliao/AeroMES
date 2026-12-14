"""Local Chinese embeddings and source-faithful Markdown chunks. Never fetch user URLs."""
from collections import OrderedDict
import hashlib
import json
import logging
import os
from pathlib import Path
import re
import threading
import urllib.request

ROOT=Path(__file__).resolve().parents[1]
CACHE=ROOT/'runtime/models'
MODEL='BAAI/bge-small-zh-v1.5'
os.environ.setdefault('HF_HUB_DISABLE_TELEMETRY','1')
os.environ.setdefault('HF_HUB_DISABLE_XET','1')
_encoder=None
_lock=threading.RLock()
_vectors=OrderedDict()


def terms(text, limit=40):
    import jieba
    jieba.setLogLevel(logging.ERROR)
    # Keep operational vocabulary and document codes together, remove common question words.
    stop={'的','了','是','我','你','它','这个','那个','请','如何','什么','可以','是否','为什么','怎么','一下','我们','已经','一个','哪些','现在'}
    result=[]
    for word in jieba.cut_for_search(text.lower()):
        if word not in stop and re.fullmatch(r'[\w-]{2,50}',word,re.UNICODE) and word not in result:result.append(word)
    return result[:limit]


def encoder():
    global _encoder
    with _lock:
        if _encoder is None:
            from fastembed import TextEmbedding
            CACHE.mkdir(parents=True,exist_ok=True)
            _encoder=TextEmbedding(model_name=MODEL,cache_dir=str(CACHE),threads=2,local_files_only=True)
        return _encoder


def encode(texts):
    # Content-addressed process cache for embeddings only; no ACL/search-result cache.
    output=[]
    with _lock:
        for text in texts:
            key=hashlib.sha256((MODEL+'\n'+text).encode()).hexdigest()
            if key not in _vectors:
                value=next(iter(encoder().embed([text]))).tolist()
                if len(value)!=512:raise ValueError('Embedding model dimension mismatch')
                _vectors[key]=value
                while len(_vectors)>256:_vectors.popitem(last=False)
            else:_vectors.move_to_end(key)
            output.append(_vectors[key])
    return output


def chunks(content):
    if not isinstance(content,str) or not 0<len(content)<=40000:raise ValueError('Text length invalid')
    result=[];section='正文';start=0
    # Preserve exact Unicode codepoint offsets, including headings and whitespace.
    for match in re.finditer(r'(?m)^#{1,4}\s+[^\r\n]+',content):
        if match.start()>start:
            result.extend(split_section(content,start,match.start(),section))
        start=match.start();section=match.group().lstrip('#').strip()[:240]
    result.extend(split_section(content,start,len(content),section))
    if not result or len(result)>100:raise ValueError('Too many chunks; split the document')
    return result


def split_section(content,start,end,section):
    result=[]
    while start<end:
        limit=min(start+350,end)
        if limit<end:
            boundary=max(content.rfind('\n',start+160,limit),content.rfind('。',start+160,limit))
            if boundary>start:limit=boundary+1
        text=content[start:limit]
        if text.strip():result.append(dict(start=start,end=limit,section=section,content=text,
            hash=hashlib.sha256(text.encode()).hexdigest(),terms=' '.join(terms(section+' '+text,1000))))
        start=limit
    return result


def search(runtime,query,key='knowledge_1'):
    query=query.strip()[:500]
    return runtime.request('/knowledge/search',dict(key=key,query=query,model=MODEL,terms=terms(query),embedding=encode([query])[0]))


def index_revision(base,revision,lease,capability):
    if not re.fullmatch(r'http://127\.0\.0\.1:[0-9]+',base):raise ValueError('Fixed loopback required')
    url=base+'/knowledge-runtime/'+revision
    headers={'Authorization':capability,'X-Index-Lease':lease,'Content-Type':'application/json'}
    def request(body=None):
        req=urllib.request.Request(url,headers=headers,data=None if body is None else json.dumps(body,ensure_ascii=False).encode())
        with urllib.request.urlopen(req,timeout=25) as response:
            data=json.loads(response.read(3_000_001))
            if data.get('code')!=0:raise ValueError('Index runtime rejected')
            return data['data']
    context=request()
    if context['model']!=MODEL or hashlib.sha256(context['content'].encode()).hexdigest()!=context['contentHash']:raise ValueError('Index source mismatch')
    pieces=chunks(context['content'])
    vectors=encode([piece['content'] for piece in pieces])
    for piece,vector in zip(pieces,vectors):piece['embedding']=vector
    return request(dict(model=MODEL,contentHash=context['contentHash'],chunks=pieces))
