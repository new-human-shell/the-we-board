package org.rootenterprise.voiceqa;

import android.content.Intent;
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
        active=true;
        new Thread(() -> listen(callback)).start();
    }
    private void listen(Callback callback) {
        int rate=16000;
        int size=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord mic=null;
        try (Recognizer decoder = new Recognizer(Editor.model,rate)) {
            mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,rate,AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,Math.max(size,8192));
            mic.startRecording();
            if (mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("No microphone");
            callback.readyForSpeech(new Bundle());
            Log.i("MicProof","MIC_READY");
            short[] pcm=new short[1600]; int captured=0, peak=0;
            while (active && captured<rate*14) {
                int read=mic.read(pcm,0,pcm.length);
                if (read<=0) throw new IllegalStateException("AudioRecord read " + read);
                for (int i=0;i<read;i++) peak=Math.max(peak,Math.abs((int)pcm[i]));
                captured+=read;
                String transcription=null;
                if (decoder.acceptWaveForm(pcm,read)) transcription=new JSONObject(decoder.getResult()).optString("text");
                else if (captured>=rate*14) transcription=new JSONObject(decoder.getFinalResult()).optString("text");
                if (transcription!=null && !transcription.trim().isEmpty()) {
                    Log.i("MicProof","OFFLINE_ASR=" +transcription+" peak="+peak+" samples="+captured);
                    ArrayList<String> results=new ArrayList<>(); results.add(transcription);
                    Bundle out=new Bundle();out.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,results);
                    callback.results(out);return;
                }
            }
            Log.w("MicProof","No offline recognition; peak="+peak+" samples="+captured);
            if (active) callback.error(SpeechRecognizer.ERROR_NO_MATCH);
        } catch (Exception e) { Log.e("MicProof","Offline recognition failed",e);try { callback.error(SpeechRecognizer.ERROR_AUDIO); } catch(Exception ignored) {} }
        finally { if(mic!=null) mic.release(); }
    }
    @Override protected void onStopListening(Callback c){active=false;}
    @Override protected void onCancel(Callback c){active=false;}
}
