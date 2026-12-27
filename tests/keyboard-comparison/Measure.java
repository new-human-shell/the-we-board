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
            if(!group.isEmpty()) {
                study();
                result.putString("result","PASS "+name+" "+group+" "+cases.length());
                finish(Activity.RESULT_OK,result);
                return;
            }
            String[][] prompts={
                {"cake","","cake"},{"the","I saw ","teh"},{"receive","Please ","recieve"},
                {"because","I agree ","becuase"},{"tomorrow","See you ","tomorow"},
                {"hello","Say ","hel"},{"dont","I think you ","dont"},{"world","Hello ","worl"},
                {"literal","I saw a ","girl"},{"i","Well, ","i"},{"across","Just ","acros"},
                {"address","The ","adress"},{"predict","I love ","you"},
                {"profanity-prefix","I said ","fuc"},{"profanity-literal","I said ","fuck"}
            };
            for(String[] p:prompts) {
                open(p[1]);
                JSONArray initial=nodes();
                if(cases.length()==0){
                    save("initial-nodes.json",initial.toString(1));
                    screenshot("initial");
                }
                Map<String,Rect> keys=keyboard(initial);
                if(keys.size()<22||!keys.containsKey("space")||!keys.containsKey("delete")){
                    screenshot("unresolved-layout");
                    save("unresolved-layout.json",initial.toString(1));
                    throw new AssertionError("Keyboard layout incomplete, keys="+keys.keySet());
                }
                for(char c:p[2].toCharArray()) {
                    Rect key=keys.get(String.valueOf(c));
                    if(key==null)throw new AssertionError("Missing key "+c);
                    tap(key);SystemClock.sleep(62);
                }
                SystemClock.sleep(420);
                JSONObject row=new JSONObject();
                row.put("case",p[0]).put("prefix",p[1]).put("touches",p[2]).put("typed",text());
                JSONArray before=freshNodes();
                save(p[0]+"-typed.json",before.toString(1));
                screenshot(p[0]+"-typed");
                row.put("strip",strip(before,keys));
                tap(keys.get("space"));SystemClock.sleep(300);
                row.put("space",text());
                JSONArray after=freshNodes();
                row.put("next",strip(after,keys));
                save(p[0]+"-space.json",after.toString(1));
                if(p[0].equals("cake")||p[0].equals("predict")) screenshot(p[0]+"-space");
                tap(keys.get("delete"));SystemClock.sleep(200);
                row.put("backspace",text());
                cases.put(row); save("results.json",cases.toString(1));
            }
            result.putString("result","PASS "+name+" "+cases.length());
            finish(Activity.RESULT_OK,result);
        }catch(Throwable e){
            result.putString("error",e.toString());
            try{ screenshot("error");save("error-nodes.json",nodes().toString(1)); }catch(Throwable ignored){}
            finish(Activity.RESULT_CANCELED,result);
        }
    }
    private void study()throws Exception{
        String all;
        try(InputStream in=getTargetContext().getAssets().open("prompts.tsv")){
            java.util.Scanner scanner=new java.util.Scanner(in,"UTF-8").useDelimiter("\\A");
            all=scanner.next();
        }
        int ordinal=0;
        for(String line:all.split("\\n")){
            String[] f=line.split("\\t",-1);
            if(!group.equals(f[0])) continue;
            ordinal++;
            if(name.equals("gboard")){
                // Fill only measurements missing from the frozen reference.
                if(group.equals("one-edit-context")&&ordinal<=16)continue;
                if(group.equals("next-word")&&ordinal<=22&&ordinal!=19)continue;
                if(group.equals("prefix-context")&&ordinal!=21)continue;
            }
            boolean next=group.equals("next-word");
            String prefix=f[1]+" "+f[2]+(next?"":" ");
            String query=f[3].toLowerCase(Locale.ROOT);
            open(next ? f[1]+" " : prefix);
            Map<String,Rect> keys=keyboard(freshNodes());
            long deadline=SystemClock.uptimeMillis()+7000;
            while((!keys.containsKey("q")||!keys.containsKey("space"))&&SystemClock.uptimeMillis()<deadline){
                SystemClock.sleep(160);keys=keyboard(freshNodes());
            }
            if(!keys.containsKey("q")||!keys.containsKey("space")){
                open(next?f[1]+" ":prefix);
                SystemClock.sleep(900);
                keys=keyboard(freshNodes());
            }
            if(!keys.containsKey("q")||!keys.containsKey("space"))continue;
            String letters=next?f[2].toLowerCase(Locale.ROOT):query;
            for(char c:letters.toCharArray()){
                Rect key=keys.get(String.valueOf(c));
                if(key==null)throw new AssertionError("missing letter "+c);
                tap(key);SystemClock.sleep(55);
            }
            if(next){SystemClock.sleep(240);tap(keys.get("space"));}
            SystemClock.sleep(900);
            String composed=text();
            JSONArray fresh=freshNodes();
            JSONArray ranked=candidateWords(fresh,keys);
            captureStrip("case-"+ordinal,fresh,keys);
            JSONObject row=new JSONObject();
            row.put("group",group).put("ordinal",ordinal).put("prefix",prefix).put("query",query).put("target",f[4])
                .put("composed",composed).put("candidates",ranked);
            if(!next){
                tap(keys.get("space"));SystemClock.sleep(260);
                row.put("space",text());
            }
            cases.put(row); save("sample.json",cases.toString(1));
            if(cases.length()==1) screenshot("sample-check");
        }
        if(cases.length()==0)throw new AssertionError("No measurable prompts");
    }
    private JSONArray candidateWords(JSONArray nodes,Map<String,Rect> keys)throws Exception{
        JSONArray header=strip(nodes,keys), words=new JSONArray();
        for(int i=0;i<header.length();i++) {
            JSONObject n=header.getJSONObject(i);
            String t=n.getString("text"), d=n.getString("desc");
            if(name.equals("gboard")){
                if(n.getString("id").equals("null")&&!d.isEmpty())words.put(d);
            }else if(!t.isEmpty()&&d.startsWith(t+", "))words.put(t);
        }
        return words;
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
    private void captureStrip(String file,JSONArray nodes,Map<String,Rect> keys)throws Exception{
        int bottom=keys.get("q").top;
        for(int i=0;i<nodes.length();i++){
            JSONObject n=nodes.getJSONObject(i);Rect r=Rect.unflattenFromString(n.getString("bounds"));
            if(r.width()>55&&n.getString("text").equals("1")&&r.top>bottom-160)bottom=Math.min(bottom,r.top);
        }
        Bitmap full=ui.takeScreenshot();
        int h=155;
        Bitmap strip=Bitmap.createBitmap(full,0,bottom-h,full.getWidth(),h);
        try(FileOutputStream f=new FileOutputStream(new File(out,name+"-"+file+".png"))){
            strip.compress(Bitmap.CompressFormat.PNG,100,f);
        }
        strip.recycle();full.recycle();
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
        for(int i=0;i<nodes.length();i++){
            JSONObject n=nodes.getJSONObject(i);Rect r=Rect.unflattenFromString(n.getString("bounds"));
            for(String s:new String[]{n.getString("desc"),n.getString("text")}){
                String l=s.toLowerCase(Locale.ROOT).trim();
                if(l.matches("[a-z](,.*)?"))map.put(l.substring(0,1),r);
                if(l.startsWith("space")||l.startsWith("english (us)")||l.equals("english"))map.put("space",r);
                if(l.equals("delete")||l.equals("backspace"))map.put("delete",r);
            }
        }
        return map;
    }
    private JSONArray strip(JSONArray nodes,Map<String,Rect> keyboard)throws Exception{
        List<JSONObject> items=new ArrayList<>();
        int top=keyboard.get("q").top;
        for(int i=0;i<nodes.length();i++){
            JSONObject n=nodes.getJSONObject(i);
            Rect r=Rect.unflattenFromString(n.getString("bounds"));
            if(r.centerY()>=top||r.height()>140)continue;
            if(n.getString("text").isEmpty()&&n.getString("desc").isEmpty())continue;
            items.add(n);
        }
        items.sort(Comparator.comparingInt(n->Rect.unflattenFromString(n.optString("bounds")).centerX()));
        return new JSONArray(items);
    }
    private void tap(Rect r){
        long t=SystemClock.uptimeMillis();
        for(int a:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent ev=MotionEvent.obtain(t,SystemClock.uptimeMillis(),a,r.centerX(),r.centerY(),0);
            ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);ui.injectInputEvent(ev,true);ev.recycle();
            if(a==MotionEvent.ACTION_DOWN)SystemClock.sleep(24);
        }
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
