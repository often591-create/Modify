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
        bitsButton=Ui.button(card,getString(R.string.depth_bits),v->editBits());
        bitsButton.setTag("dev.bits");secondary(bitsButton);
        Button chainButton=Ui.button(card,getString(R.string.chain_title),v->pipeline());
        secondary(chainButton);chainButton.setTag("dev.chain");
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
        bitsButton.setVisibility(op==0?View.VISIBLE:View.GONE);
        width.setVisibility(op==0?View.VISIBLE:View.GONE);now.setVisibility(op==1?View.VISIBLE:View.GONE);
        input.setHint(op==0?"-1   0xFF   0b1010   0o77":op==1?"1700000000s   1700000000000ms\n2026-01-01T08:00:00+08:00":getString(R.string.dev_input));
        length.setText(getString(R.string.dev_length,input.length(),input.getText().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length));
    }
    private Button bitsButton;
    private void editBits(){
        int n=8<<width.getSelectedItemPosition();
        java.math.BigInteger[] word=new java.math.BigInteger[1];
        try{word[0]=LocalCodec.bits(input.getText().toString().trim(),n);}
        catch(IllegalArgumentException invalid){input.setError(getString(R.string.depth_bits_bad));return;}
        ScrollView pane=new ScrollView(this);
        LinearLayout form=line(this,false);pad(form,14,8);pane.addView(form);
        Ui.text(form,getString(R.string.depth_bits_note),14);
        TextView report=Ui.text(form,"",14);report.setTextIsSelectable(true);
        SeekBar lo=new SeekBar(this),hi=new SeekBar(this);
        lo.setContentDescription("LSB");hi.setContentDescription("MSB");
        lo.setMax(n-1);hi.setMax(n-1);hi.setProgress(n-1);
        form.addView(lo,lp(-1,dp(this,44)));form.addView(hi,lp(-1,dp(this,44)));
        Button[] cells=new Button[n];
        Runnable refresh=()->{
            int l=lo.getProgress(),h=hi.getProgress();
            java.math.BigInteger value=LocalCodec.field(word[0],l,h,n);
            java.math.BigInteger signed=value.testBit(h-l)?value.subtract(java.math.BigInteger.ONE.shiftLeft(h-l+1)):value;
            report.setText(String.format(java.util.Locale.ROOT,"0x%x  [%d:%d]  0x%x\nuint%d  %s    int%d  %s",
                word[0],h,l,value,h-l+1,value,h-l+1,signed));
            for(int i=0;i<n;i++){
                cells[i].setText(String.format(java.util.Locale.ROOT,"%d\n%d",i,word[0].testBit(i)?1:0));
                cells[i].setAlpha(i>=l&&i<=h?1f:.65f);
            }
        };
        LinearLayout actions=line(this,true);form.addView(actions);
        int[] edits={R.string.bits_flip,R.string.bits_clear,R.string.bits_fill};
        for(int op=0;op<edits.length;op++){
            int operation=op;
            Button action=Ui.button(actions,getString(edits[op]),v->{
                word[0]=LocalCodec.editField(word[0],lo.getProgress(),hi.getProgress(),n,operation);
                refresh.run();
            });
            secondary(action);action.setLayoutParams(flex());action.setSingleLine(false);
        }
        LinearLayout row=null;
        for(int i=n-1;i>=0;i--){
            if(i%4==3){row=line(this,true);form.addView(row);}
            int bit=i;
            Button cell=Ui.button(row,"",v->{word[0]=word[0].flipBit(bit);refresh.run();});
            cell.setTag("dev.bit."+bit);cell.setLayoutParams(flex());secondary(cell);
            cell.setSingleLine(false);cells[i]=cell;
        }
        SeekBar.OnSeekBarChangeListener listener=new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){
                if(lo.getProgress()>hi.getProgress()){
                    if(bar==lo)hi.setProgress(progress);else lo.setProgress(progress);
                }
                refresh.run();
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        };
        lo.setOnSeekBarChangeListener(listener);hi.setOnSeekBarChangeListener(listener);refresh.run();
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.depth_bits)
            .setView(pane).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.depth_word,(d,w)->input.setText(String.format(java.util.Locale.ROOT,"0x%x",word[0])))
            .setNeutralButton(R.string.depth_extract,(d,w)->input.setText(String.format(java.util.Locale.ROOT,"0x%x",
                LocalCodec.field(word[0],lo.getProgress(),hi.getProgress(),n)))).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    private void pipeline(){
        TransformChain chain=new TransformChain(getPreferences(0).getString("chain","0"));
        if(chain.steps.isEmpty())chain.steps.add(mode.getSelectedItemPosition());
        String[] labels=getResources().getStringArray(R.array.dev_modes);
        ScrollView scroll=new ScrollView(this);LinearLayout box=line(this,false);pad(box,14,6);scroll.addView(box);
        Ui.text(box,getString(R.string.chain_note)+" · "+(8<<width.getSelectedItemPosition())+" bit",13);
        CheckBox batch=new CheckBox(this);batch.setChecked(chain.lines);batch.setText(R.string.chain_lines);box.addView(batch);
        LinearLayout rows=line(this,false);box.addView(rows);
        Button add=Ui.button(box,getString(R.string.chain_step),null);secondary(add);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.chain_title).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.dev_run,(d,i)->{
                chain.lines=batch.isChecked();getPreferences(0).edit().putString("chain",chain.save()).apply();convert(chain);
            }).show();
        Runnable paint=new Runnable(){
            public void run(){
                rows.removeAllViews();
                add.setEnabled(chain.steps.size()<TransformChain.LIMIT);
                dialog.getButton(-1).setEnabled(!chain.steps.isEmpty());
                for(int i=0;i<chain.steps.size();i++){
                    int at=i;
                    secondary(Ui.button(rows,(i+1)+"   "+labels[chain.steps.get(i)],v->
                        new android.app.AlertDialog.Builder(DeveloperToolsActivity.this).setItems(R.array.chain_edit,(d,n)->{
                            if(n==2)chain.steps.remove(at);
                            else{
                                int to=at+(n==0?-1:1);
                                if(to>=0&&to<chain.steps.size())java.util.Collections.swap(chain.steps,at,to);
                            }
                            run();
                        }).show()));
                }
                Motion.rows(rows);
            }
        };
        add.setOnClickListener(v->SearchPicker.show(this,R.string.chain_step,java.util.Arrays.asList(labels),i->{
            chain.steps.add(i);paint.run();
        }));
        paint.run();
    }
    private void convert(){convert(null);}
    private void convert(TransformChain pipeline){
        reset();int key=version,op=mode.getSelectedItemPosition(),bits=8<<Math.max(0,width.getSelectedItemPosition());
        String text=input.getText().toString();
        Shell.background(()->{
            String value=null;int pos=-1;
            try{value=pipeline==null?LocalCodec.run(op,text,bits,ZoneId.systemDefault()):pipeline.apply(text,bits,ZoneId.systemDefault());}
            catch(TransformChain.Failed failure){
                Shell.ui(()->{
                    if(key!=version||isFinishing()||isDestroyed())return;
                    input.setError(failure.step==0?getString(R.string.chain_limit):getString(R.string.chain_error,failure.line,failure.step));
                });return;
            }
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
