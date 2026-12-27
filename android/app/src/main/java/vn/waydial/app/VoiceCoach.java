package vn.waydial.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import java.util.Locale;

/**
 * Vietnamese spoken turn-by-turn coach for helmet intercoms or phone speaker.
 * Announces upcoming maneuvers at 300 m, 100 m, immediate (<= 25 m) and arrival.
 */
final class VoiceCoach {
    private TextToSpeech tts;
    private volatile boolean ready;
    private volatile boolean enabled;
    private String lastSpokenKey = "";
    private long lastSpokeAt;

    VoiceCoach(Context context, boolean initialEnabled) {
        this.enabled = initialEnabled;
        try {
            tts = new TextToSpeech(context.getApplicationContext(), status -> {
                if (status != TextToSpeech.SUCCESS || tts == null) return;
                int res = tts.setLanguage(new Locale("vi", "VN"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.getDefault());
                }
                tts.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
                tts.setSpeechRate(1.06f);
                ready = true;
            });
        } catch (RuntimeException ignored) {
            tts = null;
        }
    }

    boolean isEnabled() { return enabled; }

    void setEnabled(boolean on) {
        enabled = on;
        if (!on && tts != null) {
            try { tts.stop(); } catch (RuntimeException ignored) {}
        }
    }

    void reset() {
        lastSpokeAt = 0;
        lastSpokenKey = "";
        if (tts != null) {
            try { tts.stop(); } catch (RuntimeException ignored) {}
        }
    }

    void interruptGuidance() {
        if (!lastSpokenKey.isEmpty() && !lastSpokenKey.startsWith("reroute:")) reset();
    }

    void announce(int maneuverIndex, int turn, int meters, String instruction, String street, boolean arrived) {
        if (!enabled || !ready || tts == null) return;
        long now = SystemClock.elapsedRealtime();
        if (arrived || turn == 4) {
            speakOnce("arrived", instruction, now, 0);
            return;
        }
        int bucket;
        if (meters <= 25) bucket = 0;
        else if (meters <= 110) bucket = 100;
        else if (meters <= 320) bucket = 300;
        else return;

        String label = (instruction != null && !instruction.isEmpty()) ? instruction : maneuverPhrase(turn);
        if (label.isEmpty()) return;
        String key = maneuverIndex + "|" + turn + "|" + bucket + "|" + label;
        String phrase;
        if (bucket == 0) {
            phrase = label + " ngay bây giờ";
        } else {
            int rounded = Math.max(20, (meters / 10) * 10);
            phrase = "Còn " + rounded + " mét, " + label;
        }
        speakOnce(key, phrase, now, bucket == 0 ? 0 : 3500);
    }

    void sayRerouting() {
        if (!enabled || !ready || tts == null) return;
        speakOnce("reroute:" + (SystemClock.elapsedRealtime() / 12000),
            "Đang tính lại tuyến đường mới", SystemClock.elapsedRealtime(), 6000);
    }

    void sayNewRoute() {
        if (!enabled || !ready || tts == null) return;
        speakOnce("newroute:" + (SystemClock.elapsedRealtime() / 6000),
            "Đã chuyển sang tuyến đường mới", SystemClock.elapsedRealtime(), 3000);
    }

    void saySample(String text) {
        if (!ready || tts == null || text == null || text.isEmpty()) return;
        try {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "motohud_demo");
        } catch (RuntimeException ignored) {}
    }

    private void speakOnce(String key, String text, long now, long minGapMs) {
        if (key.equals(lastSpokenKey) || now - lastSpokeAt < minGapMs) return;
        lastSpokenKey = key;
        lastSpokeAt = now;
        try {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "motohud_nav");
        } catch (RuntimeException ignored) {}
    }

    private static String maneuverPhrase(int turn) {
        switch (turn) {
            case 1: return "Rẽ trái";
            case 2: return "Rẽ phải";
            case 3: return "Vào vòng xuyến";
            case 4: return "Đến đích";
            case 5: return "Quay đầu sang trái";
            case 6: return "Quay đầu sang phải";
            default: return "Đi thẳng";
        }
    }

    void shutdown() {
        ready = false;
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (RuntimeException ignored) {}
            tts = null;
        }
    }
}
