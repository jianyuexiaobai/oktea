package com.tanukimao.top;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * Plays the brewing-finished voice prompt, one utterance at a time.
 *
 * The two default tea names use the short recordings bundled in res/raw.
 * Other names are spoken with the device's installed Chinese TextToSpeech
 * engine. If that engine is missing or has no Chinese voice data, text items
 * are skipped: the caller's short prompt tone still plays as the fallback.
 */
final class VoicePrompter {
    private static final String TAG = "TeaVoice";

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Utterance> queue = new ArrayDeque<>();

    private TextToSpeech engine;
    private boolean ready;
    private boolean unavailable;
    private boolean released;
    private boolean playing;
    private String currentUtteranceId;
    private int utteranceSequence;
    private MediaPlayer clipPlayer;

    private static final class Utterance {
        final int rawRes;
        final String text;

        Utterance(int rawRes, String text) {
            this.rawRes = rawRes;
            this.text = text;
        }
    }

    private final UtteranceProgressListener utteranceListener =
            new UtteranceProgressListener() {
                @Override
                public void onStart(String utteranceId) {
                }

                @Override
                public void onDone(String utteranceId) {
                    postFinished(utteranceId);
                }

                @Override
                public void onError(String utteranceId) {
                    postFinished(utteranceId);
                }

                @Override
                public void onError(String utteranceId, int errorCode) {
                    postFinished(utteranceId);
                }
            };

    VoicePrompter(Context context) {
        this.context = context.getApplicationContext();
        try {
            engine = new TextToSpeech(this.context, new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    onEngineInit(status);
                }
            });
        } catch (Throwable t) {
            unavailable = true;
            engine = null;
            Log.w(TAG, "TextToSpeech init failed", t);
        }
    }

    private void onEngineInit(int status) {
        if (released || engine == null) {
            return;
        }
        if (status != TextToSpeech.SUCCESS) {
            unavailable = true;
            Log.i(TAG, "TextToSpeech unavailable, status=" + status);
        } else {
            try {
                int language = engine.setLanguage(Locale.SIMPLIFIED_CHINESE);
                if (language == TextToSpeech.LANG_MISSING_DATA
                        || language == TextToSpeech.LANG_NOT_SUPPORTED) {
                    unavailable = true;
                    Log.i(TAG, "Chinese TTS not available, result=" + language);
                } else {
                    engine.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build());
                    engine.setOnUtteranceProgressListener(utteranceListener);
                    ready = true;
                    Log.i(TAG, "Chinese TTS ready");
                }
            } catch (Throwable t) {
                unavailable = true;
                Log.w(TAG, "TextToSpeech setup failed", t);
            }
        }
        if (playing) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    playNext();
                }
            });
        }
    }

    /** Removes queued speech and stops the utterance/recording in progress. */
    void clearQueue() {
        queue.clear();
        currentUtteranceId = null;
        if (engine != null) {
            try {
                engine.stop();
            } catch (Throwable ignored) {
            }
        }
        stopClip();
        playing = false;
    }

    /** Adds the voice prompt for one finished brew to the queue. */
    void addTeaDone(String name) {
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        String trimmed = name.trim();
        String baseName = trimmed.replaceFirst("#\\d+$", "");
        if ("茉莉".equals(baseName)) {
            queue.add(new Utterance(R.raw.jasminetea, null));
        } else if ("红茶".equals(baseName)) {
            queue.add(new Utterance(R.raw.redtea, null));
        } else {
            queue.add(new Utterance(0, trimmed + "好了"));
        }
    }

    /** Adds the owner-provided nearing-expiry reminder clip to the queue. */
    void addWarning() {
        queue.add(new Utterance(R.raw.expire, null));
    }

    /** Starts playing whatever has been queued. Safe to call when empty. */
    void startQueue() {
        if (released || playing || queue.isEmpty()) {
            return;
        }
        playing = true;
        playNext();
    }

    boolean isIdle() {
        return !playing;
    }

    void stop() {
        clearQueue();
    }

    private void playNext() {
        if (!playing) {
            return;
        }
        if (released) {
            playing = false;
            return;
        }
        while (true) {
            Utterance next = queue.peek();
            if (next == null) {
                playing = false;
                return;
            }
            if (next.rawRes != 0) {
                queue.poll();
                if (playClip(next.rawRes)) {
                    return;
                }
                continue;
            }
            if (unavailable || engine == null) {
                queue.poll();
                Log.i(TAG, "TTS skipped (no Chinese engine): " + next.text);
                continue;
            }
            if (!ready) {
                // The engine is still initialising. onEngineInit() resumes us.
                return;
            }
            queue.poll();
            if (speakText(next.text)) {
                return;
            }
        }
    }

    private boolean playClip(final int rawRes) {
        final MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            AssetFileDescriptor afd = context.getResources().openRawResourceFd(rawRes);
            try {
                mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            } finally {
                afd.close();
            }
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mediaPlayer) {
                    if (clipPlayer != mediaPlayer) {
                        return;
                    }
                    clipPlayer = null;
                    try {
                        mediaPlayer.release();
                    } catch (Throwable ignored) {
                    }
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            playNext();
                        }
                    });
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mediaPlayer, int what, int extra) {
                    if (clipPlayer == mediaPlayer) {
                        clipPlayer = null;
                        try {
                            mediaPlayer.release();
                        } catch (Throwable ignored) {
                        }
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                playNext();
                            }
                        });
                    }
                    Log.w(TAG, "recorded prompt failed, raw=" + rawRes + " what=" + what);
                    return true;
                }
            });
            mp.prepare();
            clipPlayer = mp;
            mp.start();
            Log.i(TAG, "recorded prompt playing, raw=" + rawRes);
            return true;
        } catch (Throwable t) {
            if (clipPlayer == mp) {
                clipPlayer = null;
            }
            try {
                mp.release();
            } catch (Throwable ignored) {
            }
            Log.w(TAG, "recorded prompt error, raw=" + rawRes, t);
            return false;
        }
    }

    private boolean speakText(String text) {
        if (engine == null || !ready) {
            return false;
        }
        String id = "teatimer-" + (++utteranceSequence);
        currentUtteranceId = id;
        try {
            Bundle params = new Bundle();
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
            int result = engine.speak(text, TextToSpeech.QUEUE_ADD, params, id);
            if (result == TextToSpeech.ERROR) {
                currentUtteranceId = null;
                return false;
            }
            Log.i(TAG, "TTS playing: " + text);
            return true;
        } catch (Throwable t) {
            currentUtteranceId = null;
            Log.w(TAG, "TextToSpeech speak failed", t);
            return false;
        }
    }

    private void postFinished(final String utteranceId) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (currentUtteranceId != null && currentUtteranceId.equals(utteranceId)) {
                    currentUtteranceId = null;
                    playNext();
                }
            }
        });
    }

    private void stopClip() {
        MediaPlayer old = clipPlayer;
        clipPlayer = null;
        if (old != null) {
            try {
                old.setOnCompletionListener(null);
                old.setOnErrorListener(null);
            } catch (Throwable ignored) {
            }
            try {
                if (old.isPlaying()) {
                    old.stop();
                }
            } catch (Throwable ignored) {
            }
            try {
                old.release();
            } catch (Throwable ignored) {
            }
        }
    }

    void release() {
        released = true;
        clearQueue();
        if (engine != null) {
            try {
                engine.shutdown();
            } catch (Throwable ignored) {
            }
            engine = null;
        }
        ready = false;
    }
}
