'use strict';
const native = body=>window.webkit.messageHandlers.workshop.postMessage(body);
const status = s=>document.getElementById('applied').textContent=s;
const emit=(name,detail)=>window.dispatchEvent(new CustomEvent(name,{detail}));
window.Plan={command:(op,payload)=>native({action:'plan',op,payload}).catch(error=>emit('plan-result',{type:op,message:String(error)}))};
window.NativeCapabilities={
  describe:()=>JSON.stringify({version:1,operations:['page'],schemas:{page:{title:'text',html:'document'}},permissions:[],services:[],providers:[],sensors:[],intents:[]}),
  request:async(token,raw)=>{
    try{const r=JSON.parse(raw);if(r.op!=='page')throw Error('Unsupported iOS action.');
      const value=await native({action:'page',title:r.title,html:r.html});emit('native-capability',{token,ok:true,value});
    }catch(e){emit('native-capability',{token,ok:false,error:{message:e.message||String(e)}});}
  }
};
window.Snippets={exportFile:contents=>native({action:'export',contents}).catch(e=>status(String(e))),
  importFile:async()=>{try{emit('snippet-file',{json:await native({action:'import'})});}catch(e){emit('snippet-file',{message:String(e)});}}};
const bool=[true,false],colors=s=>typeof s==='string'&&/^#[0-9a-f]{6}$/i.test(s);
const literal=(s,n)=>typeof s==='string'&&s.trim()&&Array.from(s).length<=n&&!/[\p{Cc}\p{Cs}\p{Zl}\p{Zp}\u202a-\u202e\u2066-\u2069]/u.test(s);
function validRows(rows){
  return Array.isArray(rows)&&rows.length>=1&&rows.length<=3&&rows.every(r=>Array.isArray(r)&&r.length>=1&&r.length<=10&&
    r.every(k=>literal(k,12)||(k&&typeof k==='object'&&Object.keys(k).every(key=>['label','text','width','color','background'].includes(key))&&
      literal(k.label,12)&&literal(k.text,100)&&(k.width===undefined||(Number.isInteger(k.width)&&k.width>=1&&k.width<=3))&&
      (k.color===undefined||colors(k.color))&&(k.background===undefined||colors(k.background)))));
}
Workshop.setup({
  name:'We Board',places:{home:'My tools in We Board settings'},
  options:{rows:'rows',symbols:'symbols',numberRow:bool,autoCorrect:bool,autoCapitalize:bool,doubleSpacePeriod:bool,keyPreview:bool,
    haptics:bool,showSuggestions:bool,keyBorders:bool,keyHeight:{min:40,max:68},fontPercent:{min:80,max:140},cornerRadius:{min:0,max:22},
    theme:['system','slate','dark','light'],fontFamily:['sans-serif','sans-serif-medium','serif','monospace'],accent:'color'},
  check:{rows:validRows},
  merge:(a,b)=>{const rows=[...(a.rows||[]),...(b.rows||[])].slice(-3);Object.assign(a,b);if(rows.length)a.rows=rows;},
  guide:'Change the iPhone keyboard with options and blocks:[]. rows contains 1–3 rows of up to 10 literal keys. Each key is text, or {label,text,width?,color?,background?}. Use only supported keyboard options. The app does not have access to keystrokes.',
  apply:layer=>{const result=window.prompt('weboard.apply',JSON.stringify(layer));if(result!=='ok'){status(result||'Could not save keyboard changes.');return false;}status(Object.keys(layer).length?'Keyboard changes saved.':'');return true;},
  connection:online=>{document.getElementById('connect').textContent=online?'Talk to agent':'Connect agent';},
  actions:{settings:{label:'Return to keyboard settings',run:()=>native({action:'close'})}}
});
document.getElementById('done').onclick=()=>native({action:'close'});
document.getElementById('connect').onclick=()=>Workshop.open();
Workshop.refresh(); Workshop.open();
