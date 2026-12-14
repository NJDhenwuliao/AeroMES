"""Explicit one-time public model download. Runtime inference requires cached files."""
import hashlib
import json
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'agent-service'))
from knowledge_local import CACHE,MODEL
if __name__=='__main__':
    from fastembed import TextEmbedding
    CACHE.mkdir(parents=True,exist_ok=True)
    model=TextEmbedding(model_name=MODEL,cache_dir=str(CACHE),threads=2)
    vector=next(iter(model.embed(['冻结后未发占用与已发材料追溯分别处理']))).tolist()
    assert len(vector)==512
    files={str(p.relative_to(CACHE)):hashlib.sha256(p.read_bytes()).hexdigest() for p in CACHE.rglob('*') if p.is_file() and p.name!='manifest.json' and p.suffix in ('.onnx','.json','.txt')}
    (CACHE/'manifest.json').write_text(json.dumps(dict(model=MODEL,dimension=512,files=files),ensure_ascii=False,indent=2),encoding='utf-8')
    print('PASS local Chinese embedding prepared:',MODEL,'dimension',len(vector),'files',len(files))
