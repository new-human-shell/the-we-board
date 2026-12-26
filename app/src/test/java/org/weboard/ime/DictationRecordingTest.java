package org.weboard.ime;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAudioRecord;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DictationRecordingTest {
    @Test public void repairDropsOnlyTheIncompletePcmSample() throws Exception {
        File file = new File(RuntimeEnvironment.getApplication().getCacheDir(), "partial-sample.wav");
        try (RandomAccessFile interrupted = new RandomAccessFile(file, "rw")) {
            interrupted.setLength(DictationRecording.HEADER);
            interrupted.seek(DictationRecording.HEADER);
            interrupted.write(new byte[]{1, 2, 3, 4, 5});
        }
        DictationRecording.repair(file);
        byte[] result = Files.readAllBytes(file.toPath());
        ByteBuffer header = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN);
        assertArrayEquals(new byte[]{1, 2, 3, 4},
                Arrays.copyOfRange(result, DictationRecording.HEADER, result.length));
        assertEquals(result.length - 8, header.getInt(4));
        assertEquals(4, header.getInt(40));
        DictationRecording.repair(file);
        assertArrayEquals(result, Files.readAllBytes(file.toPath()));
    }

    @Test public void keepsPcmBeforeAndAfterSilenceAndFinalizesHeaderAtStop() throws Exception {
        CountDownLatch finalRead = new CountDownLatch(1);
        CountDownLatch allowFinalSamples = new CountDownLatch(1);
        AtomicInteger read = new AtomicInteger();
        AtomicReference<Boolean> finished = new AtomicReference<>();
        ShadowAudioRecord.setSourceProvider(mic -> new ShadowAudioRecord.AudioRecordSource() {
            @Override public int readInByteArray(byte[] bytes, int offset, int size, boolean blocking) {
                int i = read.getAndIncrement();
                if (i == 2) {
                    finalRead.countDown();
                    try {
                        if (!allowFinalSamples.await(5, TimeUnit.SECONDS)) return -1;
                    } catch (InterruptedException e) { return -1; }
                }
                byte sample = (byte) (i == 1 ? 0 : i + 1);
                Arrays.fill(bytes, offset, offset + 4, sample);
                return 4;
            }
        });
        File file = new File(RuntimeEnvironment.getApplication().getCacheDir(), "take.wav");
        DictationRecording capture = new DictationRecording();
        capture.start(file, new Handler(Looper.getMainLooper()), finished::set);
        try { assertTrue(finalRead.await(5, TimeUnit.SECONDS)); }
        finally {
            capture.stop();
            allowFinalSamples.countDown();
        }
        for (int i = 0; i < 100 && finished.get() == null; ++i) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertEquals(Boolean.TRUE, finished.get());
        byte[] data = Files.readAllBytes(file.toPath());
        assertArrayEquals(new byte[]{1,1,1,1,0,0,0,0,3,3,3,3}, Arrays.copyOfRange(data, 44, data.length));
        assertEquals(12, ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).getInt(40));

        // Process death can leave the initial lengths in the WAV header.
        try (RandomAccessFile interrupted = new RandomAccessFile(file, "rw")) {
            interrupted.seek(40);
            interrupted.writeInt(0);
        }
        DictationRecording.repair(file);
        assertArrayEquals(data, Files.readAllBytes(file.toPath()));
    }
}
