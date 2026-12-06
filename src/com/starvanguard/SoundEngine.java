package com.starvanguard;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/**
 * Lightweight pure-Java retro PCM synthesizer using javax.sound.sampled.
 */
public final class SoundEngine {

    private static final float SAMPLE_RATE = 22050f;
    private final ExecutorService audioExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "star-vanguard-audio");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean enabled = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void shoot() {
        playSweep(760, 220, 75, 0.22, true);
    }

    public void spread() {
        playSweep(900, 320, 90, 0.22, false);
    }

    public void hitAlien() {
        playSweep(260, 75, 110, 0.26, true);
    }

    public void hitPlayer() {
        playSweep(180, 42, 260, 0.35, true);
    }

    public void ufo() {
        playSweep(520, 680, 120, 0.14, false);
    }

    public void powerup() {
        playSweep(440, 880, 160, 0.22, false);
    }

    public void waveClear() {
        if (!enabled) return;
        audioExecutor.submit(() -> {
            int[] notes = {440, 554, 659, 880};
            for (int freq : notes) {
                renderTone(freq, freq * 1.03, 95, 0.20, false);
            }
        });
    }

    private void playSweep(double startFreq, double endFreq, int durationMs, double volume, boolean square) {
        if (!enabled) return;
        audioExecutor.submit(() -> renderTone(startFreq, endFreq, durationMs, volume, square));
    }

    private void renderTone(double startFreq, double endFreq, int durationMs, double volume, boolean square) {
        int samples = (int) ((durationMs / 1000.0) * SAMPLE_RATE);
        byte[] buffer = new byte[samples];
        double phase = 0.0;

        for (int i = 0; i < samples; i++) {
            double progress = (double) i / samples;
            double freq = startFreq + (endFreq - startFreq) * progress;
            phase += (2.0 * Math.PI * freq) / SAMPLE_RATE;

            double wave = square ? (Math.sin(phase) >= 0 ? 1.0 : -1.0) : Math.sin(phase);
            double envelope = 1.0 - progress;
            buffer[i] = (byte) (wave * envelope * volume * 127.0);
        }

        AudioFormat format = new AudioFormat(SAMPLE_RATE, 8, 1, true, false);
        try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
            line.open(format);
            line.start();
            line.write(buffer, 0, buffer.length);
            line.drain();
        } catch (Exception ignored) {
            // Audio device may be unavailable in headless environments
        }
    }
}
