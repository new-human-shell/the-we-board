package org.weboard.ime;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Records one uninterrupted stream. Even an interrupted file can be repaired from its length. */
class DictationRecording {
    static final int RATE = 16_000;
    static final int HEADER = 44;
    private AudioRecord source;
    private volatile boolean stopping;

    void start(File file, Handler main, java.util.function.Consumer<Boolean> done) throws IOException {
        int minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) throw new IOException("Unsupported microphone format");
        AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, 8192));
        RandomAccessFile audio = null;
        try {
            audio = new RandomAccessFile(file, "rw");
            audio.setLength(0);
            writeHeader(audio);
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IOException("Microphone could not start");
        } catch (IOException | RuntimeException error) {
            record.release();
            if (audio != null) audio.close();
            throw error;
        }
        source = record;
        RandomAccessFile destination = audio;
        new Thread(() -> {
            boolean success = false;
            try (RandomAccessFile output = destination) {
                byte[] buffer = new byte[4096];
                while (!stopping) {
                    int count = record.read(buffer, 0, buffer.length);
                    if (count <= 0) break;
                    output.write(buffer, 0, count);
                }
                success = stopping;
                writeHeader(output);
            } catch (IOException | RuntimeException failure) {
                success = false;
            } finally {
                synchronized (this) {
                    source = null;
                    record.release();
                }
            }
            boolean endedNormally = success;
            main.post(() -> done.accept(endedNormally));
        }, "weboard-dictation-audio").start();
    }

    synchronized void stop() {
        stopping = true;
        if (source != null) {
            try { source.stop(); } catch (IllegalStateException ignored) {}
        }
    }

    static void repair(File file) throws IOException {
        if (!file.isFile()) throw new IOException("No recorded audio");
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            long length = out.length();
            if (length < HEADER + 2) throw new IOException("No complete audio samples");
            // A partial write can leave half of the last PCM16 sample after a crash.
            if ((length & 1L) != 0) out.setLength(length - 1);
            writeHeader(out);
        }
    }

    private static void writeHeader(RandomAccessFile file) throws IOException {
        long size = Math.max(0, file.length() - HEADER) & ~1L;
        if (size > 0xffff_ffffL - 36) throw new IOException("WAV size limit exceeded");
        ByteBuffer header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0x46464952).putInt((int) size + 36).putInt(0x45564157).putInt(0x20746d66);
        header.putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2);
        header.putShort((short) 2).putShort((short) 16).putInt(0x61746164).putInt((int) size);
        file.seek(0);
        file.write(header.array());
    }
}
