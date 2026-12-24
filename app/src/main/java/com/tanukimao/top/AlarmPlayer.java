package com.tanukimao.top;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** Plays the owner-provided prompt/warning sounds and drives the vibrator patterns. */
final class AlarmPlayer {
    private final Context context;
    private MediaPlayer player;
    private Vibrator vibrator;

    AlarmPlayer(Context context) {
        this.context = context.getApplicationContext();
        Object service = this.context.getSystemService(Context.VIBRATOR_SERVICE);
        if (service instanceof Vibrator) {
            this.vibrator = (Vibrator) service;
        }
    }

    /**
     * Plays the owner-provided short prompt. When it finishes, onDone (if not
     * null) runs on the main thread so the caller can start the voice prompt
     * after the required 100 ms pause.
     */
    void playPromptTone(final Runnable onDone) {
        start(R.raw.tips, false, new long[]{0L, 250L, 150L, 250L}, -1,
                onDone == null ? null : new Runnable() {
                    @Override
                    public void run() {
                        onDone.run();
                    }
                });
    }

    /** Loops the owner-provided warning or expired reminder until stopped. */
    void playBatchAlarm(boolean expired) {
        if (expired) {
            start(R.raw.expired, true, new long[]{0L, 500L, 200L, 500L}, 0, null);
        } else {
            start(R.raw.expire, true, new long[]{0L, 500L, 200L, 500L}, 0, null);
        }
    }

    private void start(int rawId, boolean looping, long[] pattern, int repeat,
                       final Runnable onDone) {
        stop();
        MediaPlayer mediaPlayer = new MediaPlayer();
        try {
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            AssetFileDescriptor afd = context.getResources().openRawResourceFd(rawId);
            try {
                mediaPlayer.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            } finally {
                afd.close();
            }
            mediaPlayer.setLooping(looping);
            mediaPlayer.prepare();
            if (onDone != null) {
                mediaPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    @Override
                    public void onCompletion(MediaPlayer mp) {
                        if (player != mp) {
                            return;
                        }
                        player = null;
                        try {
                            mp.release();
                        } catch (Exception ignored) {
                        }
                        onDone.run();
                    }
                });
            }
            mediaPlayer.start();
            player = mediaPlayer;
        } catch (Exception e) {
            mediaPlayer.release();
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        if (vibrator != null) {
            try {
                if (Build.VERSION.SDK_INT >= 26) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, repeat));
                } else {
                    vibrator.vibrate(pattern, repeat);
                }
            } catch (Exception ignored) {
            }
        }
    }

    void stop() {
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            try {
                if (old.isPlaying()) {
                    old.stop();
                }
            } catch (Exception ignored) {
            }
            try {
                old.release();
            } catch (Exception ignored) {
            }
        }
        if (vibrator != null) {
            try {
                vibrator.cancel();
            } catch (Exception ignored) {
            }
        }
    }

    void release() {
        stop();
        vibrator = null;
    }
}
