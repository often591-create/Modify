package com.often591.modify.wifi.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.often591.modify.R;
import com.often591.modify.wifi.core.Fmt;
import com.often591.modify.wifi.data.Store;
import java.util.List;

/** Every saved recording, survey, analysis, diagnosis and speed test, newest first. */
public class HistoryActivity extends BaseActivity {
    private static final String[] KINDS = {null, Store.WIFI, "cell", Store.OBSERVE, Store.DIAGNOSE, Store.SPEED};
    private static final int[] NAMES = {R.string.wd_kind_all, R.string.wd_kind_wifi, R.string.wd_kind_cell, R.string.wd_kind_observe,
            R.string.wd_kind_diagnose, R.string.wd_kind_speed};
    private LinearLayout list;
    private final Button[] filters = new Button[KINDS.length];
    private int filter, generation;
    private Button find,coverage;
    private void showCoverage(List<Store.Session> shown){
        long[] start=new long[shown.size()],end=new long[shown.size()];
        for(int i=0;i<shown.size();i++){
            Store.Session s=shown.get(i);start[i]=s.started;end[i]=s.ended;
        }
        com.often591.modify.SessionCoverage model=new com.often591.modify.SessionCoverage(start,end);
        String summary=getString(R.string.depth_coverage)+"\n"+Fmt.clock(model.union/1000)+" / "+
            Fmt.clock(model.overlap/1000)+" / "+model.peak+" / "+model.excluded+
                "\n"+model.union+" ms · "+model.overlap+" ms · "+
                (model.union==0?"—":String.format(java.util.Locale.ROOT,"%.2f%%",100d*model.overlap/model.union));
        String[] labels=new String[model.spans.size()];
        java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",java.util.Locale.ROOT);
        for(int i=0;i<labels.length;i++){
            com.often591.modify.SessionCoverage.Span s=model.spans.get(i);
            labels[i]="× "+s.rows.size()+" · "+(s.end-s.start)+" ms\n"+fmt.format(s.start)+" → "+fmt.format(s.end);
        }
        android.widget.ListView table=new android.widget.ListView(this);
        table.addHeaderView(Ui.note(this,summary),null,false);
        table.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
        table.setOnItemClickListener((p,v,pos,id)->{
            int index=pos-table.getHeaderViewsCount();
            if(index<0||index>=labels.length)return;
            List<Integer> rows=model.spans.get(index).rows;
            List<String> titles=new java.util.ArrayList<>();
            for(int row:rows){
                Store.Session s=shown.get(row);
                titles.add("#"+s.id+" · "+kindName(this,s.kind)+"\n"+(s.title==null?"":s.title)+"\n"+fmt.format(s.started)+" → "+fmt.format(s.ended));
            }
            com.often591.modify.SearchPicker.show(this,R.string.depth_sessions,titles,i->
                startActivity(new Intent(this,SessionActivity.class).putExtra(SessionActivity.ID,shown.get(rows.get(i)).id)));
        });
        com.often591.modify.SearchPicker.owned(this,new android.app.AlertDialog.Builder(this).setTitle(R.string.depth_sessions).setView(table)
            .setPositiveButton(android.R.string.ok,null));
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putInt("kind",filter);
        super.onSaveInstanceState(out);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if(b!=null)filter=Math.max(0,Math.min(KINDS.length-1,b.getInt("kind")));
        LinearLayout page = Ui.page(this);
        LinearLayout row1 = Ui.row(this), row2 = Ui.row(this);
        for (int i = 0; i < KINDS.length; i++) {
            final int n = i;
            filters[i] = Ui.button(this, getString(NAMES[i]), v -> { filter = n; load(); });
            (i < 3 ? row1 : row2).addView(filters[i], Ui.weight());
        }
        page.addView(row1);
        page.addView(row2);
        find=Ui.button(this,getString(R.string.net_lookup),v->{});
        page.addView(find);
        coverage=Ui.button(this,getString(R.string.depth_sessions),v->{});
        page.addView(coverage);
        page.addView(Ui.note(this, getString(R.string.wd_history_hint)));
        list = Ui.column(this);
        page.addView(list);
        content(getString(R.string.wd_history), true, Ui.scroll(page));
    }

    @Override protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        for (int i = 0; i < filters.length; i++) filters[i].setTextColor(getColor(i == filter ? R.color.wd_accent : R.color.wd_text));
        final String kind = KINDS[filter];
        final int request=++generation;
        find.setEnabled(false);coverage.setEnabled(false);
        list.removeAllViews();
        new Thread(() -> {
            final List<Store.Session> shown = Store.sessions(this, kind, 500);
            runOnUiThread(() -> {
                if(request!=generation||isDestroyed()||isFinishing())return;
                find.setEnabled(!shown.isEmpty());
                coverage.setEnabled(!shown.isEmpty());coverage.setOnClickListener(v->showCoverage(shown));
                find.setOnClickListener(v->{
                    List<String> labels=new java.util.ArrayList<>();
                    for(Store.Session s:shown)labels.add(Fmt.dateTime(s.started)+" · "+kindName(this,s.kind)
                        +"\n"+(s.title==null?"":s.title)+"  #"+s.id);
                    com.often591.modify.SearchPicker.show(this,R.string.net_lookup,labels,i->
                        startActivity(new Intent(this,SessionActivity.class).putExtra(SessionActivity.ID,shown.get(i).id)));
                });
                if (shown.isEmpty()) list.addView(Ui.note(this, getString(R.string.wd_no_sessions)));
                for (Store.Session s : shown) {
                    View v = item(this, s);
                    v.setOnLongClickListener(x -> {
                        Ui.confirm(this, getString(R.string.wd_delete_confirm), getString(R.string.wd_delete), () -> new Thread(() -> {
                            Store.DeleteResult result = Store.deleteSession(this, s.id);
                            runOnUiThread(() -> {
                                if (result == Store.DeleteResult.ACTIVE)
                                    Ui.message(this, getString(R.string.wd_delete), getString(R.string.wd_data_delete_recording));
                                else load();
                            });
                        }).start());
                        return true;
                    });
                    list.addView(v);
                }
            });
        }).start();
    }

    static String kindName(Context c, String kind) {
        switch (kind) {
            case Store.WIFI: return c.getString(R.string.wd_kind_wifi);
            case Store.CELL1: return c.getString(R.string.wd_sim_n, 1);
            case Store.CELL2: return c.getString(R.string.wd_sim_n, 2);
            case Store.OBSERVE: return c.getString(R.string.wd_kind_observe);
            case Store.DIAGNOSE: return c.getString(R.string.wd_kind_diagnose);
            case Store.SPEED: return c.getString(R.string.wd_kind_speed);
            default: return kind;
        }
    }

    /** One clickable row; opens the session. */
    static View item(Context c, Store.Session s) {
        String name = s.title != null && !s.title.isEmpty() ? s.title : kindName(c, s.kind);
        long secs = s.ended > 0 ? (s.ended - s.started) / 1000 : -1;
        String line = Fmt.dateTime(s.started) + com.often591.modify.wifi.data.Lang.fw(c, "　") + kindName(c, s.kind)
                + (secs > 0 ? com.often591.modify.wifi.data.Lang.fw(c, "　") + Fmt.clock(secs) : s.ended == 0 ? com.often591.modify.wifi.data.Lang.fw(c, "　") + c.getString(R.string.wd_in_progress) : "");
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8));
        TextView t = Ui.body(c, name);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        box.addView(t);
        box.addView(Ui.note(c, line));
        box.setClickable(true);
        box.setFocusable(true);
        box.setBackgroundResource(android.R.drawable.list_selector_background);
        box.setContentDescription(name + com.often591.modify.wifi.data.Lang.fw(c, "，") + line);
        box.setOnClickListener(v -> com.often591.modify.Origin.open(c,v,new Intent(c, SessionActivity.class).putExtra(SessionActivity.ID, s.id)));
        return box;
    }
}
