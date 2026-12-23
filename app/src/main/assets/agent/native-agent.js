(() => {
  'use strict';
  const host = window.SettingsHost;
  const bool = [true, false];
  const metrics = {
    height: 'Configured portrait key height in dp',
    typeSize: 'Key font size as a percentage',
    extraKeys: 'Number of custom symbol keys',
    longPress: 'Key hold delay in milliseconds',
    suggestions: 'Number of strip candidates'
  };
  const options = {
    symbols: 'symbols', rows:'rows', ui:'ui',
    theme: ['system', 'slate', 'dark', 'light'],
    accent: 'color',
    fontFamily: ['sans-serif', 'sans-serif-medium', 'serif', 'monospace'],
    keyHeight: {min:40, max:68}, cornerRadius: {min:0, max:22},
    fontPercent: {min:80, max:140}, holdMs: {min:150, max:700},
    candidateSize: {min:18, max:36}, candidateCount: {min:3, max:6},
    numberRow: bool, keyBorders: bool, symbolHints: bool, keyPreview: bool,
    autoCorrect: bool, autoCapitalize: bool, doubleSpacePeriod: bool, glideTyping: bool
  };
  const examples = [
    {ask:'Add shortcuts for a greeting and a family emoji. Give Connect agent a new title and subtitle when connected.',
     tool:{title:'Quick replies',place:'home',blocks:[],options:{
       rows:[[{label:'Hello',text:'Hello there! ',width:2},'👨‍👩‍👧','❤️'],['→','…','≈','±']],
       ui:[{target:'agent',when:'connected',title:'Workshop',subtitle:'Talk to my agent',size:22,subtitleSize:12}]}}},

    {ask:'Add a row of math symbols above my letters and make the Enter key orange.',
     tool:{title:'Math keys',place:'home',options:{symbols:'±×÷≠≤≥∑∫π∞',accent:'#FFAD54'},
       blocks:[{type:'text',text:'One tap per symbol. The extra row stays hidden in private fields.'}]}},
    {ask:'Make the keys taller and rounder with large letters and no pop-ups.',
     tool:{title:'Big keys',place:'home',options:{keyHeight:58,cornerRadius:16,fontPercent:120,keyPreview:false},
       blocks:[{type:'value',label:'Key height',unit:'dp',expr:'height'},
         {type:'value',label:'Font size',unit:'%',expr:'typeSize'}]}}
  ];
  const targets = ['agent','globe','preferences','theme','corrections','glide','voice','emoji','clipboard','dictionary','help','about'];
  const guide = [
    'We Board can change the actual Android settings controls and insert literal text with custom keys. Use these options directly with blocks:[] instead of demonstration cards or instructions.',
    'options.rows: array of 1-3 keyboard rows, each an array of 1-10 keys. A key is a short string (same label and output) or {label,text,width?,color?,background?}. label up to 12 Unicode code points. text 1-100 literal code points, including spaces or emoji sequences. width 1..3 relative weight. Colors #RRGGBB. No newlines or control characters. New rows append, only the newest 3 are shown. Keep legacy symbols for plain single symbols only. Custom keys are suppressed on private and numeric keyboards.',
    'options.ui: array of up to 24 overrides for existing settings buttons. Each {target,when?,title?,subtitle?,size?,subtitleSize?,color?,subtitleColor?}. Targets '+targets.join(', ')+'. Use agent for Connect agent. when is connected, disconnected or always (default). title ≤60 code points, subtitle ≤100 or empty to remove it. size 12..32, subtitleSize 10..24, integers in sp. Colors #RRGGBB. Use separate title and subtitle, never line breaks. Keep current actions.',
    'Example: {"title":"Connected tools","place":"home","options":{"ui":[{"target":"agent","when":"connected","title":"Workshop","size":24,"subtitle":"Design tools","subtitleSize":12}],"rows":[["★",{"label":"Hello","text":"Hello there! ","width":2}]]},"blocks":[]}.'
  ].join('\n');
  const valid = (v,n) => typeof v==='string' && !!v.trim() && Array.from(v).length<=n &&
    !/[\p{Cc}\p{Cs}\p{Zl}\p{Zp}\u061c\u200e\u200f\u202a-\u202e\u2066-\u2069]/u.test(v);
  const between = (v,a,b) => Number.isInteger(v)&&v>=a&&v<=b;
  const color = v => typeof v==='string'&&/^#[0-9a-f]{6}$/i.test(v);
  const fields = (o,spec) => o && typeof o==='object' && !Array.isArray(o) &&
    Object.entries(o).every(([k,v])=>Object.prototype.hasOwnProperty.call(spec,k)&&spec[k](v));
  const keySpec = {label:v=>valid(v,12), text:v=>valid(v,100), width:v=>between(v,1,3), color, background:color};
  const labelSpec = {target:v=>targets.includes(v),when:v=>['always','connected','disconnected'].includes(v),
    title:v=>valid(v,60),subtitle:v=>v===''||valid(v,100),size:v=>between(v,12,32),
    subtitleSize:v=>between(v,10,24),color,subtitleColor:color};
  const check = {
    rows:v=>Array.isArray(v)&&between(v.length,1,3)&&v.every(r=>Array.isArray(r)&&between(r.length,1,10)&&
      r.every(k=>valid(k,12)||(fields(k,keySpec)&&!!k.label&&!!k.text))),
    ui:v=>Array.isArray(v)&&between(v.length,1,24)&&v.every(u=>fields(u,labelSpec)&&!!u.target&&
      Object.keys(u).some(k=>!['target','when'].includes(k)))
  };
  function merge(values, next) {
    const {rows,ui,...rest}=next;
    Object.assign(values,rest);
    if(rows)values.rows=[...(values.rows||[]),...rows].slice(-3);
    if(ui){
      const rules=new Map();
      for(const u of [...(values.ui||[]),...ui]){
        for(const when of ['connected','disconnected']){
          if(u.when && u.when!=='always' && u.when!==when)continue;
          const id=u.target+when;
          rules.set(id,{...rules.get(id),...u,when});
        }
      }
      values.ui=Array.from(rules.values());
    }
  }
  function node(parent,tag,value,cls) {
    const el=document.createElement(tag);
    if(cls)el.className=cls;
    el.textContent=value;
    parent.append(el);
    return el;
  }
  const keyData=k=>typeof k==='string'?{label:k,text:k}:k;
  function showRows(target,rows,outputs=false){
    for(const row of rows){
      const strip=node(target,'div','','custom-row');
      for(const item of row){
        const k=keyData(item);
        const key=node(strip,'bdi',k.label);
        key.style.flexGrow=k.width||1;
        if(k.color)key.style.color=k.color;
        if(k.background)key.style.background=k.background;
      }
      if(outputs)for(const k of row.map(keyData)){
        if(k.label!==k.text)node(target,'div',k.label+' → '+JSON.stringify(k.text),'custom-output');
      }
    }
  }
  function label(el,style,title){
    el.replaceChildren();
    const top=node(el,'strong',style.title||title);
    if(style.size)top.style.fontSize=style.size+'px';
    if(style.color)top.style.color=style.color;
    if(style.subtitle){
      const sub=node(el,'small',style.subtitle);
      if(style.subtitleSize)sub.style.fontSize=style.subtitleSize+'px';
      if(style.subtitleColor)sub.style.color=style.subtitleColor;
    }
  }
  function preview(el,k,v){
    if(k==='rows'){
      node(el,'small','New keyboard rows · newest three stay active');
      showRows(el,v,true);
    }else if(k==='ui'){
      for(const rule of v){
        node(el,'small',rule.target+' · '+(rule.when||'always'));
        label(node(el,'div','','custom-label'),rule,'Current title');
      }
    }else return false;
    return true;
  }
  let connected=false, active={};
  function connection(status){
    connected=status;
    const rule=active.ui?.find(u=>u.target==='agent'&&u.when===(status?'connected':'disconnected'));
    label(document.getElementById('agent-connect'),rule||{},'Connect agent');
  }
  function apply(layer) {
    if (!host.apply(JSON.stringify(layer))) return false;
    active=layer;
    connection(connected);
    const keys=document.getElementById('custom-keys');
    keys.replaceChildren();
    if(layer.symbols)showRows(keys,[Array.from(layer.symbols)]);
    showRows(keys,layer.rows||[]);
    return true;
  }
  Workshop.setup({
    name:host.name(), places:{home:'My tools in We Board settings'}, metrics, options, examples,
    read:()=>JSON.parse(host.read()),
    actions:{settings:{label:'Return to keyboard settings',run:()=>host.close()}},
    apply, merge, preview, guide, check, connection
  });
})();
