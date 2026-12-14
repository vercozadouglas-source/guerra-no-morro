package br.jogo.guerranomorro;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.Locale;

/**
 * Guerra no Morro: o jogo inteiro roda no index.html (pasta assets),
 * dentro de um WebView em tela cheia e deitado.
 * A ponte "AndroidBridge" dá ao jogo vibração e a voz do rádio (fala do Android).
 */
public class MainActivity extends Activity {

    private WebView web;
    private TextToSpeech tts;
    private volatile boolean ttsOk = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // progresso, moedas e opções (localStorage)
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setAllowContentAccess(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setTextZoom(100);                    // ignora o tamanho de fonte do sistema (não quebra o layout)
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        if (Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(false);   // sem checagem de URL: jogo é offline
        if (Build.VERSION.SDK_INT >= 29) s.setForceDark(WebSettings.FORCE_DARK_OFF);
        web.setBackgroundColor(0xFF0B0806);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient());
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);   // composição na GPU
        web.setLongClickable(false);
        web.setHapticFeedbackEnabled(false);
        web.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.addJavascriptInterface(new Ponte(), "AndroidBridge");
        setContentView(web);
        esconderBarras();

        tts = new TextToSpeech(this, status -> ttsOk = (status == TextToSpeech.SUCCESS));

        web.loadUrl("file:///android_asset/index.html");
    }

    private void esconderBarras() {
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) esconderBarras();
    }

    @Override
    protected void onPause() {
        if (web != null) web.evaluateJavascript("window.__guerraPause&&window.__guerraPause()", null);
        if (tts != null) tts.stop();
        if (web != null) web.onPause();          // suspende JS/animações em segundo plano (bateria e CPU)
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        if (web != null) web.evaluateJavascript("window.__guerraResume&&window.__guerraResume()", null);
        esconderBarras();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // o jogo decide: fecha janela, pausa, volta ao menu ou à capa; na capa, sai do app
        web.evaluateJavascript("window.__guerraBack?window.__guerraBack():'sair'", v -> {
            if (v == null || v.contains("sair")) finish();
        });
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        if (web != null) web.destroy();
        super.onDestroy();
    }

    /** Funções que o jogo chama pelo JavaScript. */
    private class Ponte {
        private Vibrator vibrador() {
            return (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        }

        @JavascriptInterface
        public void vibrate(long ms) {
            Vibrator v = vibrador();
            if (v == null || ms <= 0) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(Math.min(ms, 600), VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(Math.min(ms, 600));
        }

        @JavascriptInterface
        public void vibratePattern(String csv) {
            Vibrator v = vibrador();
            if (v == null || csv == null) return;
            try {
                String[] p = csv.split(",");
                long[] t = new long[p.length + 1];
                t[0] = 0;
                for (int i = 0; i < p.length; i++) t[i + 1] = Math.min(600, Long.parseLong(p[i].trim()));
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(t, -1));
                else v.vibrate(t, -1);
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public boolean canSpeak() { return ttsOk; }

        @JavascriptInterface
        public boolean isSpeaking() { return ttsOk && tts.isSpeaking(); }

        @JavascriptInterface
        public void speak(String text, String lang, float pitch, float rate) {
            if (!ttsOk) return;
            runOnUiThread(() -> {
                try {
                    String[] p = (lang == null ? "pt-BR" : lang).split("-");
                    Locale loc = p.length > 1 ? new Locale(p[0], p[1]) : new Locale(p[0]);
                    int ok = tts.setLanguage(loc);
                    if (ok == TextToSpeech.LANG_MISSING_DATA || ok == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(new Locale("pt", "BR"));
                    tts.setPitch(pitch);
                    tts.setSpeechRate(rate);
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "radio");
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void exit() { runOnUiThread(MainActivity.this::finish); }
    }
}
