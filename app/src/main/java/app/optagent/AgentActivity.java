package app.optagent;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.window.OnBackInvokedDispatcher;
import org.weboard.ime.R;
import org.weboard.ime.WorkshopTheme;
import org.weboard.ime.data.ImePreferences;

/** A local tool editor. Only packaged scripts can invoke these bridges.
 * SettingsAdapter implements a small allowlist specific to the containing app. */
public final class AgentActivity extends Activity {
    static final String APP_NAME = "We Board";
    static final String APP_VERSION = "1.11.4";
    static final String RETURN_SCHEME = "weboard-agent";
    private WebView web;
    private FrameLayout root;
    private volatile WorkshopTheme theme;
    private org.yhwh.runtime.NativeCapabilities capabilities;
    private FolderStream folders;
    private ChatAssistant assistant;
    private SnippetFiles snippets;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle state) {
        boolean dark = settingsDark();
        setTheme(dark ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(state);
        root=new FrameLayout(this);
        if (Build.VERSION.SDK_INT>=30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,insets)->{
                Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        web=new WebView(this);
        applyAppearance(dark);
        WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowContentAccess(false);
        s.setAllowFileAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setBlockNetworkLoads(true);
        s.setGeolocationEnabled(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new LocalAssets(getAssets()));
        assistant=ChatAssistant.attach(this,web);
        snippets=new SnippetFiles(this,web,APP_NAME);
        web.addJavascriptInterface(assistant,"Plan");
        folders=new FolderStream(this,web);
        web.addJavascriptInterface(folders,"FolderStream");
        DeviceTools.install(this,web);
        capabilities=org.yhwh.runtime.NativeCapabilities.install(this,web,LocalAssets.HOME);
        web.addJavascriptInterface(snippets,"Snippets");
        web.addJavascriptInterface(new SettingsHost(),"SettingsHost");
        root.addView(web,new FrameLayout.LayoutParams(-1,-1));
        setContentView(root);
        if (Build.VERSION.SDK_INT>=33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::back);
        web.loadUrl(LocalAssets.HOME);
    }

    private final class SettingsHost {
        @JavascriptInterface public String name(){return APP_NAME;}
        @JavascriptInterface public String appearance(){return theme.webPalette;}
        @JavascriptInterface public String read(){
            try {
                String settings=SettingsAdapter.read(getApplicationContext());
                if (settings!=null && settings.length()<=65536) return settings;
            } catch (Exception ignored) {}
            return "{}";
        }
        @JavascriptInterface public boolean apply(String settings){
            if (settings==null || settings.isEmpty() || settings.length()>65536) return false;
            try {return SettingsAdapter.apply(getApplicationContext(),settings);}
            catch (Exception ignored){return false;}
        }
        @JavascriptInterface public void close(){runOnUiThread(AgentActivity.this::finish);}
    }

    private void back(){
        if (web==null) {finish();return;}
        web.evaluateJavascript("Boolean(window.Workshop && typeof window.Workshop.back==='function' && window.Workshop.back())",
            handled->{if(!"true".equals(handled))finish();});
    }
    @Override public void onBackPressed(){back();}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(capabilities!=null&&capabilities.onActivityResult(request,result,data))return;
        if(folders!=null)folders.result(request,result,data);
        snippets.result(request,result,data);
    }
    @Override protected void onResume(){
        super.onResume();
        applyAppearance(settingsDark());
        if(assistant!=null)assistant.onResume(this);
    }

    private boolean settingsDark() {
        return new ImePreferences(this).usesDarkTheme(getResources().getConfiguration());
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        applyAppearance(settingsDark());
    }

    private void applyAppearance(boolean dark) {
        if (theme != null && theme.dark == dark) return;
        boolean loaded = theme != null;
        theme = new WorkshopTheme(this, dark);
        if (loaded) setTheme(dark ? R.style.AppThemeDark : R.style.AppThemeLight);
        root.setBackgroundColor(theme.background);
        web.setBackgroundColor(theme.background);
        getWindow().setStatusBarColor(theme.background);
        getWindow().setNavigationBarColor(Build.VERSION.SDK_INT == 26 && !dark ? 0xff2a2a2c : theme.background);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        View decor = getWindow().getDecorView();
        int icons = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 27) icons |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        int flags = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(dark ? flags & ~icons : flags | icons);
        if (loaded) web.evaluateJavascript("window.applySettingsTheme && window.applySettingsTheme()", null);
    }
    @Override protected void onPause(){
        if(assistant!=null)assistant.onPause(this);
        super.onPause();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(capabilities!=null)capabilities.onRequestPermissionsResult(request,permissions,results);
    }

    @Override protected void onDestroy(){
        if(capabilities!=null)capabilities.close();
        if(assistant!=null)assistant.detach(this);
        if(web!=null){
            web.removeJavascriptInterface("Plan");
            web.removeJavascriptInterface("FolderStream");
            web.removeJavascriptInterface("DeviceTools");
            if(folders!=null)folders.close();
            web.removeJavascriptInterface("Snippets");
            web.removeJavascriptInterface("SettingsHost");
            if(web.getParent() instanceof ViewGroup)((ViewGroup)web.getParent()).removeView(web);
            web.destroy();
            web=null;
        }
        super.onDestroy();
    }
}
