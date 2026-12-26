package com.tanukimao.top;

import android.media.AudioAttributes;

/**
 * One shared audio route for every reminder sound in the app: prompt tone,
 * warning, expired alarm, recorded voice and system TTS all use the ringtone
 * volume stream (STREAM_RING) via USAGE_NOTIFICATION_RINGTONE.
 */
final class AlertAudio {
    private AlertAudio() {
    }

    static AudioAttributes attributes(int contentType) {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(contentType)
                .build();
    }
}
