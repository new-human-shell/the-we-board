"""Send a public recording to the virtual microphone of this job's own emulator."""
import os
import sys
import time
from pathlib import Path

import grpc

sys.path.insert(0, '/tmp')
from emulator_controller_pb2 import AudioFormat, AudioPacket
from emulator_controller_pb2_grpc import EmulatorControllerStub

runtime = Path(os.environ.get('XDG_RUNTIME_DIR', '/run/user/' + str(os.getuid())))
paths = [runtime / 'avd/running', Path.home()/'.android/avd/running', Path('/tmp/android-' + os.environ['USER'])/'avd/running']
settings = []
for root in paths:
    for ini in root.glob('pid_*.ini'):
        with ini.open() as f:
            config = dict(line.rstrip().split('=', 1) for line in f if '=' in line)
        if config.get('grpc.port') == '8554' and config.get('grpc.token'):
            settings.append(config)
if len(settings) != 1:
    sys.exit('Could not identify this runner’s protected emulator control channel.')
audio = Path('/tmp/goforward.raw').read_bytes()
audio = bytes(16000) + audio + bytes(24000)
fmt = AudioFormat(samplingRate=16000, channels=AudioFormat.Mono, format=AudioFormat.AUD_FMT_S16, mode=AudioFormat.MODE_REAL_TIME)
def packets():
    for start in range(0, len(audio), 640):
        chunk = audio[start:start+640]
        yield AudioPacket(format=fmt, audio=chunk, timestamp=time.time_ns()//1000)
        time.sleep(len(chunk)/32000)
with grpc.secure_channel('127.0.0.1:8554', grpc.local_channel_credentials()) as channel:
    stub = EmulatorControllerStub(channel)
    try:
        stub.injectAudio(packets(), metadata=(('authorization', 'Bearer ' + settings[0]['grpc.token']),), timeout=9)
    except grpc.RpcError as failure:
        sys.exit('Virtual microphone returned ' + failure.code().name)
print('Submitted the real recording to the disposable Android virtual microphone.')
