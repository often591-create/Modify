package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Recycled history list; preferences and JSON are read/written on the serialized worker. */
public class ModuleActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private boolean busy;
    private TextView status;
    private ArrayAdapter<String> adapter;
    private JSONArray records = new JSONArray();
    private final List<Integer> indices = new ArrayList<>();
    private Button manage,restoreAll;
    private android.widget.EditText query;
    private android.widget.Spinner stateFilter, period;
    private List<String> labels=new ArrayList<>();
    private List<Integer> positions=new ArrayList<>();
    private boolean ready;
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        Module module;
        try { module = Module.valueOf(getIntent().getStringExtra("module")); }
        catch (RuntimeException e) { module = Module.HISTORY; }
        if (module != Module.HISTORY) { startActivity(new Intent(this,module.screen())); finish(); return; }
        setTitle(S.get(R.string.module_0));
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        int padding = (int)(16 * getResources().getDisplayMetrics().density); box.setPadding(padding,padding,padding,padding);
        box.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(padding+i.left,padding+i.top,padding+i.right,padding+i.bottom);
            } return in;
        });
        box.setBackgroundColor(Desk.canvas(this));box.setFocusableInTouchMode(true);box.requestFocus();
        Desk.top(this,box,getString(R.string.module_0),null);
        query=new android.widget.EditText(this);query.setSingleLine(true);query.setHint(R.string.hist_search);
        query.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        String pkg=getIntent().getStringExtra("package");
        if(saved==null&&pkg!=null&&Guard.validPackage(pkg))query.setText(pkg);
        if(saved==null&&getIntent().hasExtra("quick.query"))query.setText(getIntent().getStringExtra("quick.query"));
        LinearLayout search=Desk.searchBox(box,query);
        Desk.action(search,R.drawable.desk_clear,getString(R.string.desk_clear),v->query.setText(""));
        LinearLayout filters=Desk.line(this,true);box.addView(filters);
        stateFilter=spinner(filters,R.array.hist_states);period=spinner(filters,R.array.hist_dates);
        LinearLayout actions=Desk.line(this,true);box.addView(actions);
        restoreAll=Ui.button(actions,getString(R.string.module_3),v->confirmAll(true));
        restoreAll.setLayoutParams(Desk.flex());Desk.secondary(restoreAll);Desk.gap(actions,8);
        manage=Ui.button(actions,getString(R.string.hist_options),v->manageAll());
        manage.setLayoutParams(Desk.flex());Desk.secondary(manage);
        status=Ui.text(box,getString(R.string.module_1),13);
        ListView list = new ListView(this);
        list.setScrollbarFadingEnabled(false);
        adapter = new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>());
        if(saved!=null){
            query.setText(saved.getString("q",""));
            stateFilter.setSelection(saved.getInt("state"));period.setSelection(saved.getInt("time"));
        }
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable e){filter();}
        });
        Desk.surface(list,Desk.paper(this),16,true);list.setClipToOutline(true);
        list.setAdapter(adapter); list.setOnItemClickListener((parent,view,index,id) -> inspect(index));
        box.addView(list,new LinearLayout.LayoutParams(-1,0,1)); setContentView(box);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if(query!=null){out.putString("q",query.getText().toString());out.putInt("state",stateFilter.getSelectedItemPosition());
            out.putInt("time",period.getSelectedItemPosition());}
    }
    private android.widget.Spinner spinner(LinearLayout parent,int values){
        android.widget.Spinner s=new android.widget.Spinner(this);
        ArrayAdapter<String> options=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,getResources().getStringArray(values));
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setMinimumHeight(Ui.dp(this,48));
        s.setAdapter(options);
        parent.addView(s,Desk.flex());
        s.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> p,android.view.View v,int pos,long id){filter();}
            public void onNothingSelected(android.widget.AdapterView<?> p){}
        });
        return s;
    }
    private void manageAll(){
        if(busy)return;
        if(!ready){load();return;}
        String[] menu={getString(R.string.module_7),getString(R.string.module_2),getString(R.string.module_9),getString(R.string.power_history),getString(R.string.day_history),getString(R.string.depth_history)};
        new AlertDialog.Builder(this).setTitle(R.string.hist_options).setItems(menu,(dialog,index)->{
            if(busy)return;
            if(index==0){
                try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE,"Modify-changes.json"),60); }
                catch (RuntimeException e) { message(S.get(R.string.module_8,e.getMessage())); }
                return;
            }
            if(index==3){summarize();return;}
            if(index==4){days();return;}
            if(index==5){dependencies();return;}
            if(index==1)load();else confirmAll(false);
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private boolean reviewing;
    private void dependencies(){
        if(reviewing||!ready||busy)return;
        JSONArray snapshot=records;
        List<Integer> selected=new ArrayList<>(indices);
        reviewing=true;
        Shell.background(()->{
            List<String> rows=new ArrayList<>();
            List<Integer> pending=new ArrayList<>();
            int blocked=0;
            for(int id:selected){
                JSONObject item=snapshot.optJSONObject(id);
                if(!ChangeLog.outstanding(item))continue;
                boolean open=ChangeLog.canRestore(snapshot,id);
                if(!open)blocked++;
                pending.add(id);
                rows.add("#"+(id+1)+" · "+getString(open?R.string.depth_open:R.string.depth_locked)+
                    "\n"+item.optString("package")+" · "+item.optString("title"));
            }
            int locked=blocked;
            Shell.ui(()->{
                reviewing=false;
                if(isDestroyed()||isFinishing()||busy||records!=snapshot||!indices.equals(selected))return;
                AlertDialog.Builder summary=new AlertDialog.Builder(this).setTitle(R.string.depth_history)
                    .setMessage(getString(R.string.depth_history_note)+"\n\n"+getString(R.string.depth_open)+" · "+(pending.size()-locked)+
                        "\n"+getString(R.string.depth_locked)+" · "+locked+"\nΣ "+pending.size()+" / "+selected.size())
                    .setNegativeButton(android.R.string.cancel,null);
                if(!rows.isEmpty())summary.setPositiveButton(R.string.depth_history,(d,w)->
                    SearchPicker.show(this,R.string.depth_history,rows,i->{
                        if(busy||records!=snapshot)return;
                        int index=pending.get(i);
                        if(!ChangeLog.canRestore(snapshot,index))conflicts(index);
                        else message(rows.get(i)+"\n\n"+snapshot.optJSONObject(index).optString("result"));
                    }));
                if(locked>0)summary.setNeutralButton(R.string.depth_locked,(d,w)->{
                    if(busy||records!=snapshot)return;
                    List<String> blockedRows=new ArrayList<>();
                    List<Integer> ids=new ArrayList<>();
                    for(int n=0;n<pending.size();n++){
                        int id=pending.get(n);
                        if(!ChangeLog.canRestore(snapshot,id)){blockedRows.add(rows.get(n));ids.add(id);}
                    }
                    SearchPicker.show(this,R.string.depth_locked,blockedRows,n->{
                        if(!busy&&records==snapshot)conflicts(ids.get(n));
                    });
                });
                summary.show();
            });
        });
    }
    private void days(){
        java.util.Map<String,List<JSONObject>> calendar=new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        DateFormat stamp=new java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.ROOT);
        for(int i:indices){
            JSONObject record=records.optJSONObject(i);
            if(record==null)continue;
            long time=record.optLong("time");
            String key=time<=0?getString(R.string.day_unknown):stamp.format(new Date(time));
            calendar.computeIfAbsent(key,k->new ArrayList<>()).add(record);
        }
        if(calendar.isEmpty()){message(status.getText().toString());return;}
        List<String> labels=new ArrayList<>(),keys=new ArrayList<>(calendar.keySet());
        for(String day:keys){
            List<JSONObject> items=calendar.get(day);
            int irreversible=0,restored=0;
            for(JSONObject item:items){
                if(item.optBoolean("irreversible"))irreversible++;
                if("restored".equals(item.optString("state")))restored++;
            }
            labels.add(getString(R.string.day_summary,day,items.size(),irreversible,restored));
        }
        SearchPicker.show(this,R.string.day_history,labels,index->{
            List<JSONObject> items=calendar.get(keys.get(index));
            List<String> rows=new ArrayList<>();
            for(JSONObject item:items){
                long t=item.optLong("time");
                rows.add((t>0?DateFormat.getTimeInstance().format(new Date(t)):"—")+" · "+state(item)
                    +"\n"+item.optString("title")+" "+item.optString("package"));
            }
            SearchPicker.show(this,R.string.day_history,rows,pos->message(rows.get(pos)+"\n\n"+
                items.get(pos).optString("result")+"\n\n"+getString(R.string.day_note)));
        });
    }
    private void summarize(){
        java.util.Map<String,Integer> counts=new java.util.TreeMap<>();
        for(int index:indices){
            JSONObject record=records.optJSONObject(index);
            if(record==null)continue;
            String key=record.optString("package");
            if(!key.isEmpty())counts.put(key,counts.getOrDefault(key,0)+1);
        }
        List<String> keys=new ArrayList<>(counts.keySet());
        keys.sort((a,b)->Integer.compare(counts.get(b),counts.get(a)));
        if(keys.isEmpty()){message(status.getText().toString());return;}
        String[] rows=new String[keys.size()];
        for(int i=0;i<rows.length;i++)rows[i]=keys.get(i)+"  × "+counts.get(keys.get(i));
        SearchPicker.show(this,R.string.power_packages,java.util.Arrays.asList(rows),i->query.setText(keys.get(i)));
    }
    private void confirmAll(boolean restore){
        if(busy||!ready)return;
        new AlertDialog.Builder(this).setTitle(restore?R.string.module_3:R.string.module_9)
                .setMessage(getString(R.string.hist_warning)+"\n\n"+getString(restore?R.string.module_4:R.string.module_10))
                .setPositiveButton(restore?R.string.module_5:R.string.module_11,(d,w)->{
                    if(ready&&!busy)execute(()->restore?ChangeLog.restoreAll(getApplicationContext()):
                            ChangeLog.clearRestored(getApplicationContext()));
                }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private int lastMode=-1,lastTime=-1;
    private String lastQuery;
    private void filter(){
        if(!ready||busy||adapter==null)return;
        int mode=stateFilter.getSelectedItemPosition(),time=period.getSelectedItemPosition();
        String input=query.getText().toString();
        // Initial spinner callbacks can arrive after the result has already been bound.
        if(mode==lastMode&&time==lastTime&&input.equals(lastQuery))return;
        lastMode=mode;lastTime=time;lastQuery=input;
        long days=time==1?1:time==2?7:time==3?30:0;
        long now=System.currentTimeMillis();
        SmartQuery q=query.length()==0?null:new SmartQuery(input,false,false);
        indices.clear();adapter.setNotifyOnChange(false);adapter.clear();
        for(int i=0;i<positions.size();i++){
            int index=positions.get(i);
            JSONObject o=records.optJSONObject(index);
            long stamp=o==null?0:o.optLong("time");
            if(days>0&&(stamp<now-days*86400000L||stamp>now))continue;
            String s=o==null?"unknown":o.optString("state","legacy");
            boolean closed="unchanged".equals(s)||"cancelled".equals(s);
            if(mode==1&&!"applied".equals(s)||mode==2&&(closed||"applied".equals(s)||"restored".equals(s))
                    ||mode==3&&!"restored".equals(s)||mode==4&&!closed||mode==5&&(o==null||!o.optBoolean("irreversible")))continue;
            String label=labels.get(i);
            if(q!=null&&!q.matches(label+" "+s+" "+(o==null?"":o.optString("result")+" "+o.optString("package"))))continue;
            indices.add(index);adapter.add(label);
        }
        adapter.notifyDataSetChanged();
        status.setText(getString(R.string.hist_count,indices.size(),records.length())+
                (records.length()>1000?"\n"+getString(R.string.hist_latest):""));
    }
    @Override protected void onResume() { super.onResume(); Shell.connect(); if (status != null) load(); }
    private void load() {
        if (busy) return; busy=true;ready=false; buttons(); status.setText(S.get(R.string.module_12));
        Shell.background(() -> {
            try {
                ChangeLog.reconcileDisplay(getApplicationContext());
                JSONArray list = ChangeLog.all(getApplicationContext());
                List<String> rows = new ArrayList<>(); List<Integer> positions = new ArrayList<>();
                DateFormat date = list.length()==0?null:DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
                for (int i=list.length()-1;i>=Math.max(0,list.length()-1000);i--) {
                    JSONObject item=list.optJSONObject(i); positions.add(i);
                    if (item==null) rows.add(S.get(R.string.module_13, i));
                    else rows.add(item.optString("title")+"\n"+(item.optString("package").isEmpty()?"":item.optString("package")+"\n")
                            +state(item)+" · "+date.format(new Date(item.optLong("time"))));
                }
                Shell.ui(() -> {
                    if (isDestroyed()||isFinishing()) return;
                    busy=false;ready=true;records=list;lastQuery=null;this.positions=positions;labels=rows;filter();buttons();
                    String wanted=getIntent().getStringExtra("review.id");
                    if(wanted!=null){
                        getIntent().removeExtra("review.id");
                        for(int n=0;n<indices.size();n++){
                            JSONObject row=records.optJSONObject(indices.get(n));
                            if(row!=null&&wanted.equals(row.optString("id"))){inspect(n);return;}
                        }
                        message(getString(R.string.studio_emptyhistory));
                    }
                });
            } catch (Exception e) { Shell.ui(() -> { if (!isDestroyed()&&!isFinishing()) { busy=false; buttons(); status.setText(S.get(R.string.module_15, e.getMessage())); } }); }
        });
    }
    private static String state(JSONObject item) {
        String state=item.optString("state","legacy");
        if ("restored".equals(state)) return S.get(R.string.mod_st_restored);
        if ("cancelled".equals(state)) return S.get(R.string.mod_st_cancelled);
        if ("unchanged".equals(state)) return S.get(R.string.mod_st_unchanged);
        if (!"applied".equals(state)) return "legacy".equals(state)?S.get(R.string.module_16):S.get(R.string.module_17);
        return item.optBoolean("irreversible")?S.get(R.string.module_18):S.get(R.string.module_19);
    }
    private void inspect(int row) {
        if (!ready||busy||row<0||row>=indices.size()) return;
        int index=indices.get(row); JSONObject item=records.optJSONObject(index);
        if (item==null) { message(S.get(R.string.module_20)); return; }
        String expected=item.toString();
        String detail=state(item)+"\n"+item.optString("package")+"\n\n"+item.optString("result",S.get(R.string.module_21));
        boolean allowed=ChangeLog.canRestore(records,index);
        boolean blocked=ChangeLog.outstanding(item)&&!allowed;
        if(blocked)detail+=S.get(R.string.module_22);
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(item.optString("title")).setMessage(detail).setNegativeButton(S.get(R.string.module_23),null);
        if(blocked)dialog.setNeutralButton(R.string.undo_conflicts,(d,w)->conflicts(index));
        if(allowed)dialog.setPositiveButton(S.get(R.string.module_24),(d,w) -> execute(() -> ChangeLog.restoreOne(getApplicationContext(),index,expected)));
        dialog.show();
    }
    private void conflicts(int index){
        JSONArray source=records;
        Shell.background(()->{
            List<Integer> found=ChangeLog.blockers(source,index);
            List<String> titles=new ArrayList<>();
            DateFormat date=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
            for(int id:found){
                JSONObject other=source.optJSONObject(id);
                if(other==null){titles.add(getString(R.string.module_13,String.valueOf(id+1)));continue;}
                String when=other.optLong("time")>0?date.format(new Date(other.optLong("time"))):"—";
                titles.add("#"+(id+1)+" · "+when+"\n"+other.optString("title")+"\n"+other.optString("package"));
            }
            Shell.ui(()->{
                if(isFinishing()||isDestroyed()||records!=source||busy||!ready)return;
                SearchPicker.show(this,R.string.undo_conflicts,titles,i->{
                    if(records!=source||busy||!ready)return;
                    JSONObject other=source.optJSONObject(found.get(i));
                    String info=other==null?getString(R.string.module_20):state(other)+"\n"+other.optString("result",getString(R.string.module_21));
                    message(getString(R.string.undo_conflict_note)+"\n\n"+titles.get(i)+"\n\n"+info);
                });
            });
        });
    }
    private void buttons() {
        if(manage!=null){
            manage.setEnabled(!busy);
            manage.setText(!busy&&!ready?R.string.module_2:R.string.hist_options);
        }
        if(restoreAll!=null)restoreAll.setEnabled(ready&&!busy&&records.length()>0);
    }
    private void execute(ChangeLog.Operation operation) {
        if (busy) return; busy=true; buttons(); status.setText(S.get(R.string.module_25));
        Shell.background(() -> {
            Shell.Result result;
            try { result=operation.run(); } catch (Exception e) { result=new Shell.Result(false,S.get(R.string.module_26, e.getMessage())); }
            Shell.Result done=result;
            Shell.ui(() -> { if (!isDestroyed()&&!isFinishing()) { busy=false; buttons(); message(done.output); load(); } });
        });
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=60||result!=RESULT_OK||data==null||data.getData()==null) return;
        Uri target=data.getData();
        Shell.background(() -> {
            String status;
            try (OutputStream output=getContentResolver().openOutputStream(target,"wt")) {
                if (output==null) throw new IllegalStateException(S.get(R.string.module_27));
                output.write(ChangeLog.all(getApplicationContext()).toString(2).getBytes(StandardCharsets.UTF_8)); status=S.get(R.string.module_28);
            } catch (Exception e) { status=S.get(R.string.module_29, e.getMessage()); }
            String done=status; Shell.ui(() -> { if (!isDestroyed()&&!isFinishing()) message(done); });
        });
    }
    private void message(String text) { new AlertDialog.Builder(this).setMessage(text).setPositiveButton(S.get(R.string.module_30),null).show(); }
    public void measurePage(com.often591.modify.PageStats p){
        if(records==null||!ready)return;
        int outstanding=0,shown=0;
        java.util.Set<Integer> filtered=new java.util.HashSet<>(indices);
        for(int i=0;i<records.length();i++){
            JSONObject record=records.optJSONObject(i);
            if(record!=null&&ChangeLog.outstanding(record)){
                outstanding++;if(filtered.contains(i))shown++;
            }
        }
        p.add(R.string.field_total,records.length());p.add(R.string.field_pending,outstanding);
        p.add(R.string.field_visible,shown);
    }
}
