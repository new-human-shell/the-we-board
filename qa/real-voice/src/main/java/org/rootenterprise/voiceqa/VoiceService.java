package org.rootenterprise.voiceqa;

import android.content.Intent;
import android.content.Context;
import android.content.ContextParams;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;
import android.util.Log;
import org.json.JSONObject;
import org.vosk.Recognizer;
import java.util.ArrayList;

public final class VoiceService extends RecognitionService {
    private volatile boolean active;
    @Override protected void onStartListening(Intent intent, Callback callback) {
        Log.i("MicProof","Speech service opened for " + callback.getCallingUid());
        active=true;
        Context callerContext=createContext(new ContextParams.Builder().setNextAttributionSource(callback.getCallingAttributionSource()).build());
        AudioRecord input=null;
        try {
            if (!Editor.recordedFixture) {
                AudioFormat format=new AudioFormat.Builder().setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build();
                input=new AudioRecord.Builder().setContext(callerContext).setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                         .setAudioFormat(format).setBufferSizeInBytes(Math.max(8192,AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT))).build();
                input.startRecording();
            }
            final AudioRecord mic=input;new Thread(() -> listen(callback,mic)).start();
        } catch(Exception failure){if(input!=null)input.release();Log.e("MicProof","Unable to open attributed microphone",failure); try{callback.error(SpeechRecognizer.ERROR_AUDIO);}catch(Exception ignored){}}

    }
    private void listen(Callback callback, AudioRecord mic) {
        int rate=16000;
        try (Recognizer decoder = new Recognizer(Editor.model,rate); InputStream fixture=Editor.recordedFixture?getAssets().open("goforward.raw"):null) {
            if (mic!=null&&mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("No microphone");
            callback.readyForSpeech(new Bundle());
            Log.i("MicProof",mic==null?"FIXTURE_READY":"MIC_READY");
            short[] pcm=new short[1600]; int captured=0, peak=0;
            while (active && captured<rate*14) {
                int read;
                if (fixture==null) read=mic.read(pcm,0,pcm.length);
                else {
                    byte[] bytes=new byte[pcm.length*2];int count=fixture.read(bytes);
                    if(count<0) {java.util.Arrays.fill(pcm,(short)0);read=pcm.length;}
                    else {read=count/2;ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm,0,read);}
                }
                if (read<=0) throw new IllegalStateException("AudioRecord read " + read);
                for (int i=0;i<read;i++) peak=Math.max(peak,Math.abs((int)pcm[i]));
                captured+=read;
                String transcription=null;
                if (decoder.acceptWaveForm(pcm,read)) transcription=new JSONObject(decoder.getResult()).optString("text");
                else if (captured>=rate*14) transcription=new JSONObject(decoder.getFinalResult()).optString("text");
                if (transcription!=null && !transcription.trim().isEmpty()) {
                    Editor.noteRecognition(transcription);
                    Log.i("MicProof","OFFLINE_ASR=" +transcription+" peak="+peak+" samples="+captured);
                    ArrayList<String> results=new ArrayList<>(); results.add(transcription);
                    Bundle out=new Bundle();out.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,results);
                    if(mic!=null){mic.stop();mic.release();mic=null;}
                    callback.results(out);return;
                }
            }
            Log.w("MicProof","No offline recognition; peak="+peak+" samples="+captured);
            if (active) callback.error(SpeechRecognizer.ERROR_NO_MATCH);
        } catch (Exception e) { Log.e("MicProof","Offline recognition failed",e);try { callback.error(SpeechRecognizer.ERROR_AUDIO); } catch(Exception ignored) {} }
        finally { if(mic!=null) mic.release(); }
    }
    @Override protected void onStopListening(Callback c){Log.i("MicProof","Stop requested");active=false;}
    @Override protected void onCancel(Callback c){Log.i("MicProof","Canceled by framework");active=false;}
}
