package com.castlora.app;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One-shot speech recognition. */
final class Voice {
    interface Listener {
        void onHeard(List<String> guesses);
        void onVoiceProblem(String message);
    }

    private final Context context;
    private SpeechRecognizer recognizer;

    Voice(Context context) { this.context = context; }

    void listen(boolean offlineOnly, ArrayList<String> hints, final Listener listener) {
        stop();
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onVoiceProblem("This phone has no speech recognition service. Install or enable the Google app.");
            return;
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(context);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { beep(); }
            @Override public void onResults(Bundle results) {
                ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                stop();
                if (list == null || list.isEmpty()) listener.onVoiceProblem("I did not hear anything.");
                else listener.onHeard(list);
            }
            @Override public void onError(int error) {
                stop();
                listener.onVoiceProblem(describe(error));
            }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onPartialResults(Bundle partialResults) {}
            @Override public void onEvent(int eventType, Bundle params) {}
        });
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language());
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 8);
        intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.getPackageName());
        if (offlineOnly) intent.putExtra("android.speech.extra.PREFER_OFFLINE", true);
        // Android 13 and later: lean towards chess words.
        intent.putStringArrayListExtra("android.speech.extra.BIASING_STRINGS", hints);
        recognizer.startListening(intent);
    }

    private static String language() {
        Locale l = Locale.getDefault();
        if ("IN".equals(l.getCountry())) return "en-IN";
        return "en".equals(l.getLanguage()) ? l.toLanguageTag() : "en-US";
    }

    private static String describe(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "I did not catch that. Press Record and try again.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "Speech recognition needs the internet, or an offline English language pack.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Microphone permission is missing.";
            case SpeechRecognizer.ERROR_AUDIO: return "The microphone could not be used.";
            default: return "Speech recognition failed, code " + error + ". Try again.";
        }
    }

    private void beep() {
        try {
            final ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120);
            new android.os.Handler().postDelayed(new Runnable() {
                @Override public void run() { tone.release(); }
            }, 300);
        } catch (RuntimeException ignored) {
            // Some phones refuse a tone generator; listening still works.
        }
    }

    boolean listening() { return recognizer != null; }

    void stop() {
        if (recognizer == null) return;
        recognizer.destroy();
        recognizer = null;
    }
}
