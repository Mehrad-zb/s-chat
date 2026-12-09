package ca.satingraphic.eliwan;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Locale;

/**
 * ELIWAN Alphabet. The whole app (page, fonts, pictures) is packed in the APK's assets and shown
 * full screen; nothing is loaded from the internet. This class adds the two things a packed page
 * cannot do by itself: speaking with the phone's voice and listening with its speech recogniser.
 */
public class MainActivity extends Activity {
    private WebView web;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SpeechRecognizer stt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);                    // keeps each child's progress on the device
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        setContentView(web);

        tts = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) return;
            tts.setLanguage(Locale.US);
            tts.setSpeechRate(0.9f);
            tts.setPitch(1.1f);
            try {   // prefer a woman's voice that works offline, when the phone has one
                for (Voice v : tts.getVoices()) {
                    if (v.getLocale() != null && "en".equals(v.getLocale().getLanguage())
                            && "US".equals(v.getLocale().getCountry())
                            && !v.isNetworkConnectionRequired()
                            && v.getName().toLowerCase(Locale.ROOT).contains("female")) {
                        tts.setVoice(v);
                        break;
                    }
                }
            } catch (Exception ignored) { }
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { js("window.__ttsDone&&window.__ttsDone('" + id + "')"); }
                @Override public void onError(String id) { js("window.__ttsDone&&window.__ttsDone('" + id + "')"); }
            });
            ttsReady = true;
        });

        web.loadUrl("file:///android_asset/index.html");
    }

    private void js(final String code) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    /** Called from the page as window.AndroidApp.*  */
    private class Bridge {
        @JavascriptInterface
        public void speak(String text, String id) {
            if (id == null || !id.matches("u[0-9]+")) return;
            if (!ttsReady) { js("window.__ttsDone&&window.__ttsDone('" + id + "')"); return; }
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
        }

        @JavascriptInterface
        public void stopSpeak() {
            if (ttsReady) tts.stop();
        }

        @JavascriptInterface
        public void listen(final String lang) {
            runOnUiThread(() -> startListening());
        }

        @JavascriptInterface
        public void stopListen() {
            runOnUiThread(() -> { if (stt != null) stt.cancel(); });
        }
    }

    private void startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
            js("window.__sttError&&window.__sttError('permission')");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            js("window.__sttError&&window.__sttError('unavailable')");
            return;
        }
        if (stt == null) {
            stt = SpeechRecognizer.createSpeechRecognizer(this);
            stt.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) { }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onPartialResults(Bundle partialResults) { }
                @Override public void onEvent(int eventType, Bundle params) { }
                @Override public void onError(int error) {
                    js("window.__sttError&&window.__sttError('" + error + "')");
                }
                @Override public void onResults(Bundle results) {
                    ArrayList<String> heard = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    JSONArray out = new JSONArray();
                    if (heard != null) for (String h : heard) out.put(h);
                    js("window.__sttResult&&window.__sttResult(" + out.toString() + ")");
                }
            });
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        stt.startListening(i);
    }

    /** The phone's Back button acts like the app's own back arrow; on the first screen it closes the app. */
    @Override
    public void onBackPressed() {
        web.evaluateJavascript(
            "(function(){var b=document.querySelector('.bar .round[aria-label=\"Home\"]');if(b){b.click();return 1}return 0})()",
            value -> { if (!"1".equals(value)) finish(); });
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (ttsReady) tts.stop();
        if (web != null) web.evaluateJavascript("try{musicOff()}catch(e){}", null);
    }

    @Override
    protected void onDestroy() {
        if (tts != null) tts.shutdown();
        if (stt != null) stt.destroy();
        super.onDestroy();
    }
}
