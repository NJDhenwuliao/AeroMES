"""Fixed, read-only course tools. No SQL, internal token or user-defined HTTP URL."""
import json
import urllib.error
import urllib.parse
import urllib.request

BASE='http://127.0.0.1:8080/api'

class ToolError(Exception):
    def __init__(self,message,code='UPSTREAM'):
        super().__init__(message);self.code=code

class Gateway:
    def __init__(self,token=''):self.token=token
    def request(self,path,body=None):
        headers={'Content-Type':'application/json; charset=utf-8'}
        if self.token:headers['Authorization']='Bearer '+self.token
        data=json.dumps(body,ensure_ascii=False).encode() if body is not None else None
        req=urllib.request.Request(BASE+path,data=data,headers=headers,method='POST' if data else 'GET')
        try:
            with urllib.request.urlopen(req,timeout=8) as response:result=json.load(response)
        except urllib.error.HTTPError as error:
            try:result=json.load(error)
            except Exception:raise ToolError('课程服务响应失败') from None
        except (urllib.error.URLError,TimeoutError):raise ToolError('课程服务暂不可用或超时') from None
        if result.get('code')!=0:raise ToolError(result.get('msg','工具查询失败'),result.get('code'))
        return result['data']
    def login(self,username,password):return self.request('/auth/login',{'empNo':username,'password':password})
    def work_order(self,no):return self.request('/order/work-order/'+urllib.parse.quote(no,safe=''))
    def operations(self,no):return self.request('/process/operation?'+urllib.parse.urlencode({'woNo':no}))
    def feeding(self,no):return self.request('/material/feeding/'+urllib.parse.quote(no,safe=''))
    def shortages(self,no):return self.request('/material/shortage/'+urllib.parse.quote(no,safe=''))
    def inspections(self,no):return self.request('/process/inspection/page?'+urllib.parse.urlencode({'woNo':no,'size':200}))

TOOLS={
    'get_work_order_status': {'description':'获取指定工单的状态、计划数量、日期和车间'},
    'get_operation_exceptions': {'description':'查询指定工单各道工序状态、待返工和检验数量'},
    'get_material_readiness': {'description':'查询指定工单的需求、已领及缺料信息'},
    'get_inspection_evidence': {'description':'查询指定工单原始检验凭证，最多200条并标注截断'},
}

def select(row,keys):return {key:row.get(key) for key in keys}

class WorkOrderTools:
    def __init__(self,gateway,identity,wo_no):
        if not set(identity.get('roles',[])) & {'ADMIN','SUPERVISOR','PLANNER','QC'}:
            raise ToolError('当前扩展仅允许主管、计划员、QC及管理员分析工单',1003)
        self.gateway=gateway;self.identity=identity;self.wo_no=wo_no
        self.order=None
    def authorize(self):
        self.order=self.gateway.work_order(self.wo_no)
        if self.order.get('woNo')!=self.wo_no:raise ToolError('工具返回工单不匹配')
        roles=self.identity.get('roles',[]);scope=self.identity.get('workshop')
        if 'ADMIN' not in roles and 'SUPERVISOR' in roles and scope and scope!='全厂' and scope!=self.order.get('workshop'):
            raise ToolError('不能查询其他车间工单',1003)
    def invoke(self,name):
        if name not in TOOLS:raise ToolError('工具不在允许列表',1003)
        if self.order is None:self.authorize()
        if name=='get_work_order_status':
            return select(self.order,['woNo','partNo','workshop','status','planQty','doneQty','planStartDate','planEndDate','actualEndDate','actualProgress','expediteFlag'])
        if name=='get_operation_exceptions':
            return [select(row,['woNo','opSeq','opName','status','revision','planQty','doneQty','okQty','ngQty','inspectionQty','reworkPending','stdHours','hourUnit','transferred','holdReason']) for row in self.gateway.operations(self.wo_no) if row.get('woNo')==self.wo_no]
        if name=='get_material_readiness':
            return {'feeding':[select(row,['woNo','materialCode','quotaQty','issuedQty']) for row in self.gateway.feeding(self.wo_no) if row.get('woNo')==self.wo_no],
                    'shortages':self.gateway.shortages(self.wo_no)}
        page=self.gateway.inspections(self.wo_no)
        return {'records':[select(row,['inspectNo','woNo','opSeq','inspectedQty','ngQty','result','reinspection','inspectTime']) for row in page['records'] if row.get('woNo')==self.wo_no],
                'total':page['total'],'truncated':page['total']>len(page['records'])}
