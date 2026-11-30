'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const html = fs.readFileSync(path.join(__dirname, 'index.html'), 'utf8');
const script = html.match(/<script>([\s\S]*?)<\/script>/);
assert.ok(script, 'Browser script missing');
new vm.Script(script[1], {filename:'whiteboard-browser.js'});

let displayedStrokes=0;
let client;
const ctx={
  fillRect(){}, beginPath(){}, arc(){}, moveTo(){}, lineTo(){}, fill(){},
  stroke(){displayedStrokes++;},
};
const elements={
  paper:{width:0,height:0,getContext(){return ctx;}},
  cursor:{style:{},classList:{toggle(){}}},
  status:{dataset:{}},
  message:{textContent:''}
};
const sandbox={
  document:{getElementById(id){return elements[id];}},
  innerWidth:1200,innerHeight:900,devicePixelRatio:1,
  addEventListener(){},
  EventSource:class {constructor(){client=this;}},
  console
};
vm.runInNewContext(script[1],sandbox,{filename:'whiteboard-browser.js'});
const send=event=>client.onmessage({data:JSON.stringify(event)});
const sheet={type:'snapshot',docId:'test',pageWidth:1000,scrollY:0,
  viewWidth:1000,viewHeight:800,strokes:[
    {id:11,width:3,points:[[10,10],[100,100]]},
    {id:22,width:3,points:[[200,200],[300,300]]}
  ]};

displayedStrokes=0;
send(sheet);
assert.equal(displayedStrokes,2,'Initial note should display both strokes');

displayedStrokes=0;
send({type:'erase-stroke',id:11});
assert.equal(displayedStrokes,1,'Exact erase ID should remove a whole stroke');

displayedStrokes=0;
send({type:'sample',action:'move',eraser:true,x:100,y:100,w:1000,h:800});
assert.equal(displayedStrokes,0,'Eraser motion must not paint an unmatched white brush');

displayedStrokes=0;
send(sheet);
send({type:'history',events:[{type:'erase-stroke',id:11}]});
assert.equal(displayedStrokes,1,'History should rebuild erased IDs after reconnect');

displayedStrokes=0;
send({...sheet,strokes:[sheet.strokes[1]]});
assert.equal(displayedStrokes,1,'Authoritative saved note should replace provisional erase');
console.log('Mac browser erase synchronization checks passed');
