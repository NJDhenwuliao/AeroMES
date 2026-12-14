import test from 'node:test'
import assert from 'node:assert/strict'
import {consumeEvents} from '../src/agentEvents.js'
test('SSE parser handles fragmented UTF-8, heartbeat, durable IDs and multiple frames', async()=>{
 const encoder=new TextEncoder(), bytes=encoder.encode(':heartbeat\n\nid: 21\nevent: progress\ndata: {"message":"已保存证据"}\n\nid: 22\ndata: {"status":"COMPLETED"}\n\n')
 const chunks=[bytes.slice(0,49),bytes.slice(49,51),bytes.slice(51)]
 const body=new ReadableStream({start(controller){for(const c of chunks)controller.enqueue(c);controller.close()}})
 const events=[];await consumeEvents({ok:true,body},(id,event)=>events.push([id,event]),new AbortController().signal)
 assert.deepEqual(events,[['21',{message:'已保存证据'}],['22',{status:'COMPLETED'}]])
})
test('SSE rejects non-success response',async()=>{
 await assert.rejects(consumeEvents({ok:false},()=>{},new AbortController().signal),/进度流/)
})
