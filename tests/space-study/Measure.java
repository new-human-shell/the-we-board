package org.weboard.keyboardprobe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

/** Measures two installed input methods through the same editor and touchscreen. */
public final class Measure extends Instrumentation {
    private String name, pkg, group;
    private UiAutomation ui;
    private Editor editor;
    private File out;
    private final JSONArray cases=new JSONArray();

    @Override public void onCreate(Bundle opts) {
        super.onCreate(opts);
        name=opts.getString("name"); pkg=opts.getString("pkg"); group=opts.getString("group", ""); start();
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            ui=getUiAutomation();
            AccessibilityServiceInfo cfg=ui.getServiceInfo();
            cfg.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            ui.setServiceInfo(cfg);
            out=getTargetContext().getFilesDir();
            study();
            result.putString("result","PASS "+name+" "+group+" "+cases.length());
            finish(Activity.RESULT_OK,result);
        }catch(Throwable e){
            result.putString("error",e.toString());
            try{ screenshot("error");save("error-nodes.json",nodes().toString(1)); }catch(Throwable ignored){}
            finish(Activity.RESULT_CANCELED,result);
        }
    }
    private void study()throws Exception{
        String all;
        try(InputStream in=getTargetContext().getAssets().open("cases.tsv")){
            all=new Scanner(in,"UTF-8").useDelimiter("\\A").next();
        }
        for(String line:all.split("\\n")){
            String[] f=line.split("\\t",-1);
            if(!group.equals(f[1]))continue;
            String prefix=f[3]+" "+f[4]+" ";
            JSONArray attempts=new JSONArray();
            for(int n=0;n<3;n++){
                JSONObject attempt=trial(prefix,f[5]);
                attempts.put(attempt);
                if(attempt.optBoolean("ack"))break;
            }
            JSONObject last=attempts.getJSONObject(attempts.length()-1);
            JSONObject r=new JSONObject().put("id",Integer.parseInt(f[0])).put("shard",group)
                .put("kind",f[2]).put("prefix",prefix).put("keys",f[5]).put("target",f[6])
                .put("ack",last.optBoolean("ack")).put("after",last.optString("after")).put("attempts",attempts);
            cases.put(r);save("space.json",cases.toString(1));
        }
        if(cases.length()!=30)throw new AssertionError("expected 30 cases, got "+cases.length());
    }

    private JSONObject trial(String prefix,String query)throws Exception{
        JSONObject r=new JSONObject();
        open(prefix);
        Map<String,Rect> keys=keyboard(freshNodes());
        long d=SystemClock.uptimeMillis()+5000;
        while((keys.size()<26||!keys.containsKey("space"))&&SystemClock.uptimeMillis()<d){
            SystemClock.sleep(120);keys=keyboard(freshNodes());
        }
        if(keys.size()<26||!keys.containsKey("space")) return r.put("error","keyboard geometry");
        for(char c:query.toCharArray()){
            Rect key=keys.get(String.valueOf(c));
            if(key==null)return r.put("error","key missing: "+c);
            tap(key);SystemClock.sleep(80);
        }
        SystemClock.sleep(260);
        String expected=prefix+query,typed=text();
        r.put("typed",typed);
        if(!typed.equalsIgnoreCase(expected))return r.put("error","wrong stimulus");
        Map<String,Rect> now=keyboard(freshNodes());
        Rect space=now.get("space");
        if(space==null)return r.put("error","space missing");
        runOnMainSync(()->editor.arm());
        r.put("spaceTouch",space.flattenToString()).put("injected",tap(space));
        long until=SystemClock.uptimeMillis()+3000;
        while(SystemClock.uptimeMillis()<until){
            String[] observed={""};long[] times={0};
            runOnMainSync(()->{observed[0]=editor.field.getText().toString();times[0]=editor.lastMutation;});
            if(observed[0].endsWith(" ")&&SystemClock.uptimeMillis()-times[0]>=220)break;
            SystemClock.sleep(30);
        }
        final String[] observed={""},log={""};
        runOnMainSync(()->{observed[0]=editor.field.getText().toString();log[0]=editor.events.toString();});
        JSONArray events=new JSONArray(log[0]);
        boolean ack=observed[0].endsWith(" ")&&events.length()>0;
        return r.put("ack",ack).put("after",observed[0]).put("editorEvents",events);
    }

    private void open(String prefix)throws Exception{
        if(editor!=null)runOnMainSync(()->editor.finish());
        Intent intent=new Intent(getTargetContext(),Editor.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        intent.putExtra("prefix",prefix);
        editor=(Editor)startActivitySync(intent);
        long until=SystemClock.uptimeMillis()+8000;
        do{SystemClock.sleep(150);if(nodes().length()>10)break;}while(SystemClock.uptimeMillis()<until);
        SystemClock.sleep(420);
    }
    private String text(){
        final String[] read={""};runOnMainSync(()->read[0]=editor.field.getText().toString());return read[0];
    }
    private JSONArray freshNodes()throws Exception{
        if(!ui.clearCache())throw new AssertionError("Cannot refresh accessibility cache");
        return nodes();
    }
    private JSONArray nodes()throws Exception {
        JSONArray a=new JSONArray();
        for(AccessibilityWindowInfo win:ui.getWindows()){
            AccessibilityNodeInfo root=win.getRoot();
            if(root==null||!pkg.contentEquals(root.getPackageName()))continue;
            ArrayDeque<AccessibilityNodeInfo> q=new ArrayDeque<>();q.add(root);
            while(!q.isEmpty()){
                AccessibilityNodeInfo n=q.remove();
                Rect r=new Rect();n.getBoundsInScreen(r);
                String t=String.valueOf(n.getText()),d=String.valueOf(n.getContentDescription());
                if(n.isVisibleToUser()&&!r.isEmpty()&&(!"null".equals(t)||!"null".equals(d)||n.getViewIdResourceName()!=null)){
                    a.put(new JSONObject().put("text","null".equals(t)?"":t).put("desc","null".equals(d)?"":d)
                        .put("id",String.valueOf(n.getViewIdResourceName())).put("bounds",r.flattenToString()));
                }
                for(int j=0;j<n.getChildCount();j++){
                    AccessibilityNodeInfo c=n.getChild(j);if(c!=null)q.add(c);
                }
            }
        }
        return a;
    }
    private Map<String,Rect> keyboard(JSONArray nodes)throws Exception {
        Map<String,Rect> map=new HashMap<>();
        // A prediction may itself be the single letter "a" or "I". Resolve
        // letters only in the three physical QWERTY rows, never in the strip.
        int firstRow=-1;
        for(int i=0;i<nodes.length();i++){
            JSONObject n=nodes.getJSONObject(i);
            String d=n.getString("desc").toLowerCase(Locale.ROOT);
            if(n.getString("text").equalsIgnoreCase("q")||d.equals("q")||d.startsWith("q, hold for")||n.getString("id").endsWith("/key_pos_0_0")){
                Rect r=Rect.unflattenFromString(n.getString("bounds"));
                firstRow=Math.max(firstRow,r.top);
            }
        }
        if(firstRow<0)return map;
        for(int i=0;i<nodes.length();i++){
            JSONObject n=nodes.getJSONObject(i);Rect r=Rect.unflattenFromString(n.getString("bounds"));
            if(r.top<firstRow-4)continue;
            for(String s:new String[]{n.getString("desc"),n.getString("text")}){
                String l=s.toLowerCase(Locale.ROOT).trim();
                if(l.matches("[a-z](,.*)?"))map.put(l.substring(0,1),r);
                if(l.startsWith("space")||l.startsWith("english (us)")||l.equals("english"))map.put("space",r);
                if(l.equals("delete")||l.equals("backspace"))map.put("delete",r);
            }
        }
        return map;
    }
    private boolean tap(Rect r){
        boolean accepted=true;
        long t=SystemClock.uptimeMillis();
        for(int a:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent ev=MotionEvent.obtain(t,SystemClock.uptimeMillis(),a,r.centerX(),r.centerY(),0);
            ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);accepted &= ui.injectInputEvent(ev,true);ev.recycle();
            if(a==MotionEvent.ACTION_DOWN)SystemClock.sleep(34);
        }
        return accepted;
    }
    private void save(String file,String data)throws Exception{
        try(FileOutputStream f=new FileOutputStream(new File(out,name+"-"+file))){f.write(data.getBytes("UTF-8"));}
    }
    private void screenshot(String file)throws Exception{
        Bitmap bm=ui.takeScreenshot();
        try(FileOutputStream f=new FileOutputStream(new File(out,name+"-"+file+".png"))){bm.compress(Bitmap.CompressFormat.PNG,100,f);}
        bm.recycle();
    }
}
