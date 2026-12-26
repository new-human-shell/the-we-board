package app.optagent;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.weboard.ime.speech.SpeechDecoder;

/** All model loading and decoding is serialized off the IME thread. */
final class RecordedSpeech {
    static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "weboard-speech"));
    private static final String ASSET = "ggml-tiny-q5_1.bin";
    private long job;
    private boolean canceled;

    synchronized void cancel() {
        canceled = true;
        if (job != 0) SpeechDecoder.stopJob(job);
    }

    String decode(Context context, File recording) throws IOException {
        File dir = context.getCodeCacheDir();
        File model = new File(dir, "whisper-tiny-81871056.bin");
        if (!model.isFile() || model.length() != 32152673L) {
            File temp = File.createTempFile("model-", ".tmp", dir);
            try {
                try (InputStream asset = context.getAssets().open(ASSET)) {
                    Files.copy(asset, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                Files.move(temp.toPath(), model.toPath(), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } finally { temp.delete(); }
        }
        synchronized (this) {
            if (canceled) throw new IOException("Canceled");
            job = SpeechDecoder.newJob();
        }
        try {
            return new String(SpeechDecoder.decode(job, model.getPath(), recording.getPath()), StandardCharsets.UTF_8).trim();
        } finally {
            synchronized (this) {
                SpeechDecoder.freeJob(job);
                job = 0;
            }
        }
    }
}
