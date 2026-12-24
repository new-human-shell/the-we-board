import json, re, subprocess, sys, time, xml.etree.ElementTree as ET
from pathlib import Path


def cmd(*args):return subprocess.check_output(args,text=True)
def adb(*args):return cmd('adb',*args)
def wait_log(text,timeout=70):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        out=adb('logcat','-d','-s','MicProof:I')
        if text in out:return out
        time.sleep(.15)
    print('Recognition service selected:',adb('shell','settings','get','secure','voice_recognition_service'))
    print(adb('logcat','-d','-t','600','AndroidRuntime:E','RecognitionService:V','SpeechRecognitionManagerService:V','AppOps:W','AudioRecord:E','*:S')[-8000:])
    raise RuntimeError('Timeout waiting for '+text+'\n'+out)
def nodes():
    adb('shell','uiautomator','dump','/sdcard/micproof.xml')
    return list(ET.fromstring(adb('shell','cat','/sdcard/micproof.xml')).iter('node'))
def tap_node(f):
    for _ in range(6):
        tree=nodes()
        for node in tree:
            if not f(node):continue
            x1,y1,x2,y2=map(int,re.findall(r'\d+',node.get('bounds')))
            adb('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));return
    raise RuntimeError('Missing ordinary UI action: '+repr([(n.get('text'),n.get('content-desc')) for n in tree if n.get('text') or n.get('content-desc')]))

mode=sys.argv[1];assert mode in ('recorded','microphone');adb('logcat','-c');adb('shell','am','force-stop','org.rootenterprise.voiceqa')
board='org.weboard.ime.preview';helper='org.rootenterprise.voiceqa'; comp=board+'/org.weboard.ime.WeboardService'
adb('install','-r','/tmp/board-voice-test.apk');adb('install','-r','qa/real-voice/build/outputs/apk/debug/real-voice-debug.apk')
adb('install','-r','qa/real-voice/probe/build/outputs/apk/debug/probe-debug.apk')
adb('shell','settings','put','secure','show_ime_with_hard_keyboard','1')
for pkg in (board,helper):adb('shell','pm','grant',pkg,'android.permission.RECORD_AUDIO')
adb('shell','ime','enable',comp);adb('shell','ime','set',comp);adb('shell','settings','put','secure','voice_recognition_service',helper+'/.VoiceService');adb('emu','avd','hostmicoff')
adb('shell','input','keyevent','82');adb('shell','am','start','-n',helper+'/.Editor','--ez','recorded','true' if mode=='recorded' else 'false');wait_log('MODEL_READY');adb('shell','settings','put','secure','voice_recognition_service',helper+'/.VoiceService')
tap_node(lambda n: n.get('class')=='android.widget.EditText')
probe=adb('shell','am','instrument','-w','org.rootenterprise.voiceprobe/.Probe')
button=re.search(r'mic=(\d+),(\d+)',probe)
if not button:
    ime=adb('shell','dumpsys','input_method')
    print('\n'.join(s for s in ime.splitlines() if any(k in s for k in ['mInputShown','mCurMethodId','mShowRequested'])))
    raise RuntimeError('Microphone control unavailable: '+probe)
if 'clicked=true' not in probe: adb('shell','input','tap',button[1],button[2])
if mode=='microphone':
    wait_log('MIC_READY')
    delivery=subprocess.run(['/tmp/voice-grpc/bin/python','qa/real-voice/inject-recording.py'],check=False)
    print('Virtual audio stream exit:',delivery.returncode,flush=True)
else: wait_log('FIXTURE_READY')
trace=wait_log('OFFLINE_ASR=',30); match=re.search(r'OFFLINE_ASR=(.*?) peak=(\d+) samples=(\d+)',trace);assert match,trace
value=match[1];assert value.lower()=='go forward ten meters' and int(match[2])>0,match.groups()
for _ in range(5):
    words=[n.get('text','').strip() for n in nodes() if n.get('class')=='android.widget.EditText']
    if words and words[0].lower()==value.lower():break
else: raise RuntimeError('Recognizer response did not reach original edit field: '+repr(words))
receipt={'input':mode,'fixture':'CMU goforward.raw','provider':'Vosk offline Android RecognitionService','transcript':value,'editor':words[0],'samples':int(match[3]),'peak':int(match[2]),'liveAccountConnected':False,'cleanupRequested':False,'app':'org.weboard.ime.preview','version':'1.11.1','code':115}
print(json.dumps(receipt,indent=2));Path('mic-proof-'+mode+'.json').write_text(json.dumps(receipt,indent=2)+'\n')
