package com.often591.modify;

import android.app.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;

final class PackageHashes {
    static void show(InstallActivity a,List<ArchiveReader.InstallSet> sets){
        List<String> names=new ArrayList<>(),hashes=new ArrayList<>();
        for(ArchiveReader.InstallSet set:sets){
            for(ArchiveReader.Part apk:set.parts){
                String split=apk.manifest.split;
                names.add(set.pkg+"\nAPK · "+(split.isEmpty()?"base":split)+" · "+InstallCheck.bytes(apk.reviewed.bytes));
                hashes.add(apk.reviewed.sha256);
            }
            for(ArchiveReader.Obb obb:set.obbs){
                names.add(set.pkg+"\nOBB · "+FilePolicy.name(obb.target)+" · "+InstallCheck.bytes(obb.reviewed.bytes));
                hashes.add(obb.reviewed.sha256);
            }
        }
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=line(a,false);pad(box,16,8);scroll.addView(box);
        Ui.text(box,a.getString(R.string.parts_note),14);
        List<String> searchable=new ArrayList<>();
        for(int i=0;i<names.size();i++)searchable.add(names.get(i)+"\nSHA-256\n"+hashes.get(i));
        secondary(Ui.button(box,a.getString(R.string.parts_list)+" · "+names.size(),v->
            SearchPicker.show(a,R.string.parts_list,names,searchable,i->new AlertDialog.Builder(a).setTitle(R.string.parts_title)
                .setMessage(names.get(i)+"\n\nSHA-256\n"+hashes.get(i))
                .setNeutralButton(android.R.string.copy,(d,w)->copyReport(a,"SHA-256",hashes.get(i)))
                .setPositiveButton(android.R.string.ok,null).show())));
        String manifest=String.join("\n",hashes);
        if(!manifest.isEmpty()&&manifest.length()<=PackageDigestList.MAX){
            secondary(Ui.button(box,a.getString(android.R.string.copy)+" · SHA-256 × "+hashes.size(),
                v->copyReport(a,"SHA-256",manifest)));
        }
        EditText input=new EditText(a);input.setTag("install.hash.input");
        input.setHint("SHA-256 / SHA256SUMS");input.setMinLines(2);input.setMaxLines(5);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setFilters(new InputFilter[]{(src,start,end,dest,first,last)->{
            if(dest.length()-last+first+end-start<=PackageDigestList.MAX)return null;
            input.setError(a.getString(R.string.parts_limit));return dest.subSequence(first,last);
        }});
        box.addView(input,lp(-1,-2));
        Button check=Ui.button(box,a.getString(R.string.parts_compare),null);
        check.setEnabled(false);check.setTag("install.hash.check");
        Button trace=Ui.button(box,a.getString(R.string.depth_part_detail),null);
        secondary(trace);trace.setVisibility(View.GONE);
        TextView verdict=Ui.text(box,"",15);verdict.setTag("install.hash.status");
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(R.string.parts_title)
            .setView(scroll).setPositiveButton(android.R.string.ok,null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        int[] revision={0};
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence text,int start,int count,int after){}
            public void onTextChanged(CharSequence text,int start,int before,int count){
                revision[0]++;trace.setVisibility(View.GONE);trace.setOnClickListener(null);verdict.setText("");check.setEnabled(text.length()!=0);
            }
            public void afterTextChanged(Editable text){}
        });
        check.setOnClickListener(v->{
            String raw=input.getText().toString();int request=++revision[0];
            check.setEnabled(false);verdict.setText(R.string.perm_6);
            Shell.background(()->{
                PackageDigestList.Result result=PackageDigestList.check(hashes,raw);
                Shell.ui(()->{
                    if(request!=revision[0]||!dialog.isShowing()||a.isDestroyed()||a.isFinishing())return;
                    check.setEnabled(true);
                    StringBuilder text=new StringBuilder(a.getString(result.complete()?R.string.parts_ok:R.string.parts_no));
                    text.append("\n").append(a.getString(R.string.parts_counts,result.matches,hashes.size(),result.extra,result.invalid));
                    for(int i:result.unlisted)text.append("\n\n").append(names.get(i));
                    trace.setVisibility(result.byLine.isEmpty()?View.GONE:View.VISIBLE);
                    trace.setOnClickListener(click->{
                        List<String> rows=new ArrayList<>();
                        String[] lines=raw.split("\\r?\\n");
                        for(Map.Entry<Integer,Integer> entry:result.byLine.entrySet()){
                            int id=entry.getValue();
                            rows.add("#"+entry.getKey()+"  "+(id<0?a.getString(id==-1?R.string.depth_extra:R.string.depth_invalid):
                                "→ #"+(id+1)+"  "+names.get(id)));
                        }
                        List<Integer> numbers=new ArrayList<>(result.byLine.keySet());
                        SearchPicker.show(a,R.string.depth_part_detail,rows,i->{
                            int line=numbers.get(i);
                            int start=0;
                            for(int n=1;n<line;n++)start=raw.indexOf('\n',start)+1;
                            if(request==revision[0]&&dialog.isShowing()){
                                input.requestFocus();input.setSelection(start,start+lines[line-1].length());
                            }
                        });
                    });
                    verdict.setText(text);Motion.reveal(verdict,6,0);
                });
            });
        });
        a.present(dialog);Motion.rows(box);
    }
}
