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
    symbols: 'symbols',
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
    {ask:'Add a row of math symbols above my letters and make the Enter key orange.',
     tool:{title:'Math keys',place:'home',options:{symbols:'±×÷≠≤≥∑∫π∞',accent:'#FFAD54'},
       blocks:[{type:'text',text:'One tap per symbol. The extra row stays hidden in private fields.'}]}},
    {ask:'Make the keys taller and rounder with large letters and no pop-ups.',
     tool:{title:'Big keys',place:'home',options:{keyHeight:58,cornerRadius:16,fontPercent:120,keyPreview:false},
       blocks:[{type:'value',label:'Key height',unit:'dp',expr:'height'},
         {type:'value',label:'Font size',unit:'%',expr:'typeSize'}]}}
  ];
  function apply(layer) {
    if (!host.apply(JSON.stringify(layer))) return false;
    const keys = document.getElementById('custom-keys');
    keys.replaceChildren();
    for (const symbol of Array.from(layer.symbols || '')) {
      const key = document.createElement('bdi');
      key.textContent = symbol;
      keys.append(key);
    }
    return true;
  }
  Workshop.setup({
    name:host.name(), places:{home:'My tools in We Board settings'}, metrics, options, examples,
    read:()=>JSON.parse(host.read()),
    actions:{settings:{label:'Return to keyboard settings',run:()=>host.close()}},
    apply
  });
})();
