import {test} from 'node:test'
import assert from 'node:assert/strict'
import {mergeBalls,mergeChat} from './live.js'
test('ball merge is ordered, deduplicated and bounded',()=>{
 assert.deepEqual(mergeBalls([{seq:2,commentary:'old'},{seq:1}],[{seq:2,commentary:'new'},{seq:3}],2),[{seq:2,commentary:'new'},{seq:3}])
})
test('chat merge does not duplicate optimistic response and WebSocket event',()=>{
 const message={id:'a',timestamp:2,text:'Hello'}
 assert.deepEqual(mergeChat([message],[{id:'b',timestamp:1},message]),[{id:'b',timestamp:1},message])
})
