package org.rootenterprise.voiceprobe;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.accessibility.AccessibilityNodeInfo;
public final class Probe extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private AccessibilityNodeInfo microphone(AccessibilityNodeInfo n) {
        if (n==null) return null;
        if ("org.weboard.ime.preview".contentEquals(String.valueOf(n.getPackageName())) && "Voice typing".contentEquals(String.valueOf(n.getContentDescription()))) {
            Rect r=new Rect();n.getBoundsInScreen(r);if (!r.isEmpty()) return n;
        }
        for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo r=microphone(n.getChild(i));if(r!=null)return r;}
        return null;
    }
    @Override public void onStart() {
        UiAutomation ui=getUiAutomation();AccessibilityServiceInfo info=ui.getServiceInfo();
        info.flags|=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;ui.setServiceInfo(info);
        Bundle out=new Bundle();long end=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<end){
            for(AccessibilityWindowInfo window:ui.getWindows()){
                if(window.getType()!=AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                out.putBoolean("foundImeWindow",true);AccessibilityNodeInfo button=microphone(window.getRoot());
                if(button!=null){Rect r=new Rect();button.getBoundsInScreen(r);out.putBoolean("clicked",button.performAction(AccessibilityNodeInfo.ACTION_CLICK));out.putString("mic",r.centerX()+","+r.centerY());finish(0,out);return;}
            }
            SystemClock.sleep(250);
        }
        finish(1,out);
    }
}
