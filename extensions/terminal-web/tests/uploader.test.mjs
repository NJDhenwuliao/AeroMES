import {test} from 'node:test'
import assert from 'node:assert/strict'
import {newCommand,parseWorkCode,validateReport} from '../src/domain.js'
import {uploadCommand} from '../src/uploader.js'
const user={userId:1,empNo:'EXT-01'}, op={woNo:'WO-EXT-001',opSeq:10,revision:7,status:'加工中',planQty:5,doneQty:0}
const form={reportQty:2,ngQty:0,prepHours:.1,runHours:.2}
const command=()=>newCommand(user,'browser-installation',op,form)
const persist=async()=>{}
test('扫码和数量工时边界仍然有效',()=>{
 assert.deepEqual(parseWorkCode('aeromes://work-order/WO-EXT-001?opSeq=20'),{woNo:'WO-EXT-001',opSeq:20})
 for(const text of ['https://example.com','aeromes://admin/x','../internal','WO-X?opSeq=2'])assert.throws(()=>parseWorkCode(text))
 assert.throws(()=>validateReport({...form,reportQty:6},op));assert.throws(()=>validateReport({...form,runHours:.123},op))
})
test('终端只登记扩展命令，不再直接调用原报工API',async()=>{
 const c=command(),calls=[]
 const result=await uploadCommand(c,{persist,api:async(p,m,b)=>{calls.push([p,m,b]);return m==='PUT'?{status:'REGISTERED'}:{status:'ACCEPTED',receipt:{reportNo:'R1'},dispatched:true}}})
 assert.equal(result.status,'accepted');assert.equal(c.status,'pending');assert.equal(calls.length,2)
 assert.ok(calls.every(([p])=>p.startsWith('/ext/')));assert.equal(calls[0][2].payload.requestKey,undefined)
 assert.equal(calls[0][2].priorSubmission,false)
})
test('服务端执行成功但响应丢失，重登原命令只核对不重发',async()=>{
 const c=command();let sent=0,registered=false
 const api=async(p,m)=>{if(m==='PUT')return {status:registered?'ACCEPTED':'REGISTERED'}
 if(p.endsWith('/dispatch')){sent++;registered=true;throw {uncertain:true,message:'网络未确认结果'}}
 assert.ok(p.endsWith('/reconcile'));return {status:'ACCEPTED',receipt:{reportNo:'R1'},dispatched:true}}
 const pending=await uploadCommand(c,{persist,api});assert.equal(pending.status,'pending')
 const recovered=await uploadCommand(pending,{persist,api});assert.equal(recovered.status,'accepted');assert.equal(sent,1)
 assert.equal(recovered.priorSubmission,false)
})
test('旧版已尝试提交命令携带历史不确定性；无回执只核对',async()=>{
 const c={...command(),dispatched:true,definitelyRejected:true};let writes=0
 const result=await uploadCommand(c,{persist,api:async(p,m,b)=>{if(m==='PUT'){assert.equal(b.priorSubmission,true);return {status:'UNKNOWN',uncertain:true}}
 if(p.endsWith('/dispatch'))writes++;return {status:'UNKNOWN',uncertain:true,message:'历史结果不确定'}}})
 assert.equal(result.status,'conflict');assert.equal(writes,0);assert.equal(result.definitelyRejected,false)
})
test('后来权限拒绝不能覆盖历史不确定性',async()=>{
 const c={...command(),dispatched:true}
 const result=await uploadCommand(c,{persist,api:async(p,m)=>{if(m==='PUT')return {status:'UNKNOWN',uncertain:true};throw {code:'COURSE_FORBIDDEN',message:'拒绝'}}})
 assert.equal(result.status,'conflict');assert.equal(result.definitelyRejected,false);assert.equal(result.dispatched,true)
})
test('版本冲突不自动持续重试；鉴权失败保留原命令',async()=>{
 const result=await uploadCommand(command(),{persist,api:async(p,m)=>m==='PUT'?{status:'REGISTERED'}:{status:'REVIEW',uncertain:false,message:'版本变化'}})
 assert.equal(result.status,'conflict')
 const expired=await uploadCommand(command(),{persist,api:async()=>{throw {code:'AUTH',message:'登录已过期'}}})
 assert.equal(expired.status,'pending');assert.equal(expired.needsLogin,true)
})
test('本机存储失败不发起远程请求',async()=>{
 let calls=0;await assert.rejects(uploadCommand(command(),{persist:async()=>{throw Error('quota')},api:async()=>calls++}));assert.equal(calls,0)
})
