package org.weboard.keyboardprobe;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.*;
import android.view.KeyEvent;
import android.view.inputmethod.*;
import android.widget.EditText;
import org.json.*;

public final class Editor extends Activity {
    EditText field;
    JSONArray events = new JSONArray();
    long armedAt;
    long lastMutation;
    private void record(String op, String argument) {
        if(armedAt==0)return;
        try {
            events.put(new JSONObject().put("ms",SystemClock.uptimeMillis()-armedAt).put("op",op)
                    .put("arg",argument).put("text",field.getText().toString()));
            if(op.equals("textChanged"))lastMutation=SystemClock.uptimeMillis();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    void arm(){
        armedAt=SystemClock.uptimeMillis();lastMutation=armedAt;events=new JSONArray();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        field=new EditText(this){
            @Override public InputConnection onCreateInputConnection(EditorInfo info){
                InputConnection target=super.onCreateInputConnection(info);
                if(target==null)return null;
                return new InputConnectionWrapper(target,false){
                    @Override public boolean commitText(CharSequence v,int pos){
                        boolean ok=super.commitText(v,pos);record("commitText",v.toString());return ok;
                    }
                    @Override public boolean setComposingText(CharSequence v,int pos){
                        boolean ok=super.setComposingText(v,pos);record("setComposingText",v.toString());return ok;
                    }
                    @Override public boolean deleteSurroundingText(int a,int b){
                        boolean ok=super.deleteSurroundingText(a,b);record("deleteSurroundingText",a+","+b);return ok;
                    }
                    @Override public boolean finishComposingText(){
                        boolean ok=super.finishComposingText();record("finishComposingText","");return ok;
                    }
                    @Override public boolean beginBatchEdit(){
                        boolean ok=super.beginBatchEdit();record("beginBatchEdit","");return ok;
                    }
                    @Override public boolean endBatchEdit(){
                        boolean ok=super.endBatchEdit();record("endBatchEdit","");return ok;
                    }
                    @Override public boolean sendKeyEvent(KeyEvent event){
                        boolean ok=super.sendKeyEvent(event);record("keyEvent",event.getKeyCode()+"/"+event.getAction());return ok;
                    }
                };
            }
        };
        field.setSingleLine(false);field.setGravity(android.view.Gravity.TOP);field.setTextSize(24);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setText(getIntent().getStringExtra("prefix"));field.setSelection(field.length());
        field.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int c,int e){}
            public void onTextChanged(CharSequence s,int a,int c,int e){record("textChanged",s.toString());}
            public void afterTextChanged(Editable s){}
        });
        setContentView(field);field.requestFocus();
        field.postDelayed(()->((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT),150);
    }
}
