package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.ZoneId;
import static com.often591.modify.Desk.*;

public final class DeveloperToolsActivity extends Activity {
    private Spinner mode,width;
    private EditText input;
    private Button now,next,copy;
    private TextView output,length;
    private int version;
    private int previousMode=-1,previousWidth=-1;
    private String result;
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    private static final class Draft {
        int mode,width;String input;
    }
    @Override public Object onRetainNonConfigurationInstance(){
        Draft d=new Draft();d.mode=mode.getSelectedItemPosition();d.width=width.getSelectedItemPosition();d.input=input.getText().toString();return d;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout page=Ui.page(this);
        top(this,page,getString(R.string.dev_title),null);
        LinearLayout card=panel(page);
        mode=new Spinner(this);card.addView(mode,lp(-1,-2));
        mode.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,getResources().getStringArray(R.array.dev_modes)));
        mode.setTag("dev.mode");
        width=new Spinner(this);card.addView(width,lp(-1,-2));
        width.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"8 bit","16 bit","32 bit","64 bit"}));
        width.setSelection(2);
        input=new EditText(this);input.setTag("dev.input");input.setMinLines(3);input.setMaxLines(8);
        input.setTypeface(android.graphics.Typeface.MONOSPACE);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setFilters(new InputFilter[]{(src,start,end,dest,first,last)->{
            if(dest.length()-last+first+end-start<=LocalCodec.MAX)return null;
            input.setError(getString(R.string.dev_large));return dest.subSequence(first,last);
        }});
        card.addView(input,lp(-1,-2));
        now=Ui.button(card,getString(R.string.dev_now),v->input.setText(currentTime()));secondary(now);
        length=Ui.text(card,"",13);
        LinearLayout controls=line(this,true);card.addView(controls);
        Button run=Ui.button(controls,getString(R.string.dev_run),v->convert());
        run.setTag("dev.run");run.setLayoutParams(flex());gap(controls,8);
        Button clear=Ui.button(controls,getString(R.string.desk_clear),v->input.setText(""));
        clear.setLayoutParams(flex());secondary(clear);
        output=Ui.text(card,"",15);output.setTag("dev.result");output.setTypeface(android.graphics.Typeface.MONOSPACE);
        output.setTextIsSelectable(true);output.setMaxLines(22);output.setHorizontallyScrolling(false);
        output.setMovementMethod(android.text.method.ScrollingMovementMethod.getInstance());
        copy=Ui.button(card,getString(android.R.string.copy),v->{if(result!=null)copyReport(this,getString(R.string.dev_title),result);});
        next=Ui.button(card,getString(R.string.dev_next),v->{
            String value=result;int i=mode.getSelectedItemPosition();
            if(value==null||value.length()>LocalCodec.MAX)return;
            input.setText(value);
            if(i>=2&&i<=9)mode.setSelection(i^1);
            if(i==11||i==12)mode.setSelection(23-i);
        });
        secondary(next);
        Ui.text(page,getString(R.string.dev_note),13);
        if(getLastNonConfigurationInstance() instanceof Draft){
            Draft d=(Draft)getLastNonConfigurationInstance();mode.setSelection(d.mode);width.setSelection(d.width);input.setText(d.input);
        }else if(getIntent().getBooleanExtra("time",false)){mode.setSelection(1);input.setText(currentTime());}
        AdapterView.OnItemSelectedListener options=new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int i,long id){
                if(previousMode!=mode.getSelectedItemPosition()||previousWidth!=width.getSelectedItemPosition())reset();
            }
        };
        mode.setOnItemSelectedListener(options);width.setOnItemSelectedListener(options);
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){reset();}
            public void afterTextChanged(Editable value){}
        });
        reset();Motion.rows(page);
    }
    private String currentTime(){return Long.toString(System.currentTimeMillis())+"ms";}
    private void reset(){
        version++;result=null;output.setText("");copy.setEnabled(false);next.setEnabled(false);
        int op=mode.getSelectedItemPosition();
        previousMode=op;previousWidth=width.getSelectedItemPosition();
        width.setVisibility(op==0?View.VISIBLE:View.GONE);now.setVisibility(op==1?View.VISIBLE:View.GONE);
        input.setHint(op==0?"-1   0xFF   0b1010   0o77":op==1?"1700000000s   1700000000000ms\n2026-01-01T08:00:00+08:00":getString(R.string.dev_input));
        length.setText(getString(R.string.dev_length,input.length(),input.getText().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length));
    }
    private void convert(){
        reset();int key=version,op=mode.getSelectedItemPosition(),bits=8<<Math.max(0,width.getSelectedItemPosition());
        String text=input.getText().toString();
        Shell.background(()->{
            String value=null;int pos=-1;
            try{value=LocalCodec.run(op,text,bits,ZoneId.systemDefault());}
            catch(JsonLayout.Invalid bad){pos=bad.offset;}
            catch(Exception ignored){}
            String converted=value;int position=pos;
            Shell.ui(()->{
                if(key!=version||isFinishing()||isDestroyed())return;
                if(converted==null){
                    if(position>=0){input.setSelection(Math.min(position,input.length()));input.setError(getString(R.string.dev_invalid,position+1));}
                    else input.setError(getString(R.string.dev_fail));
                    return;
                }
                result=converted;
                output.setText(converted);output.scrollTo(0,0);Motion.reveal(output,6,0);
                copy.setEnabled(!converted.isEmpty());next.setEnabled(converted.length()<=LocalCodec.MAX);
            });
        });
    }
}
