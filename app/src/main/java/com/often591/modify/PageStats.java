package com.often591.modify;

import android.app.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;

/** Numeric summaries only. Comparison marks live no longer than the activity. */
public final class PageStats {
    private static final Map<Activity,PageStats> marks=new WeakHashMap<>();
    final Map<String,Double> values=new LinkedHashMap<>();
    private final Map<String,String> units=new HashMap<>();
    private final long at=System.currentTimeMillis();
    private final android.content.res.Resources res;
    PageStats(Activity a){res=a.getResources();}
    public void add(int title,double value){add(res.getString(title),value,"");}
    public void add(int title,double value,String unit){add(res.getString(title),value,unit);}
    public void add(String title,double value,String unit){
        values.put(title,value);units.put(title,unit);
    }
    public void sizes(long total,long unknown,long largest){
        add(R.string.field_size,total," B");add(R.string.field_missing,unknown);
        add(R.string.field_largest,largest<0?Double.NaN:largest," B");
    }
    public void distribution(String name,List<? extends Number> samples,String unit){
        List<Double> sorted=new ArrayList<>();
        for(Number n:samples)if(n!=null&&Double.isFinite(n.doubleValue()))sorted.add(n.doubleValue());
        Collections.sort(sorted);
        add(name+" · n",sorted.size(),"");
        if(sorted.isEmpty())return;
        for(int q:new int[]{10,50,95}){
            int i=(int)Math.ceil(q/100d*sorted.size())-1;
            add(name+" · P"+q,sorted.get(i),unit);
        }
    }
    static String format(double value){
        if(!Double.isFinite(value))return "—";
        if(Math.rint(value)==value)return Long.toString((long)value);
        return String.format(Locale.ROOT,"%.2f",value);
    }
    static PageStats collect(Activity a,Module m){
        PageStats p=new PageStats(a);
        switch(m){
            case WORKBENCH:((WorkbenchActivity)a).measurePage(p);break;
            case INSTALL:((InstallActivity)a).measurePage(p);break;
            case CONVERT:((ConvertActivity)a).measurePage(p);break;
            case DOWNLOAD:((com.often591.modify.wifi.ui.DownloadActivity)a).measurePage(p);break;
            case INTEGRITY:((IntegrityActivity)a).measurePage(p);break;
            case PHOTO_GRADE:((PhotoGradeActivity)a).measurePage(p);break;
            case NETWORK:((com.often591.modify.wifi.ui.MainActivity)a).measurePage(p);break;
            case BLUETOOTH:((BluetoothAudioActivity)a).measurePage(p);break;
            case BUG_REPORT:((BugReportActivity)a).measurePage(p);break;
            case TV_REMOTE:((com.often591.modify.tv.MainActivity)a).measurePage(p);break;
            case CLOCK:((ClockActivity)a).measurePage(p);break;
            case CAPABILITIES:((CapabilityActivity)a).measurePage(p);break;
            case APPS:((AppsActivity)a).measurePage(p);break;
            case MONITOR:((MonitorActivity)a).measurePage(p);break;
            case FILES:((FilesActivity)a).measurePage(p);break;
            case HISTORY:((ModuleActivity)a).measurePage(p);break;
            case RECYCLE:((RecycleActivity)a).measurePage(p);break;
            case PRELOADED:((PreinstalledActivity)a).measurePage(p);break;
            case ADB_HOST:((AdbHostActivity)a).measurePage(p);break;
        }
        return p;
    }
    static void show(Activity a,Module module){
        PageStats p=collect(a,module),before=marks.get(a);
        ScrollView scroll=new ScrollView(a);LinearLayout body=line(a,false);scroll.addView(body);pad(body,18,8);
        StringBuilder table=new StringBuilder(a.getString(ToolCatalog.byName(module.name()).title)).append('\t').append(new Date(p.at)).append('\n');
        Ui.text(body,a.getString(p.values.isEmpty()?R.string.field_idle:R.string.field_tip),14);
        if(before!=null){
            Ui.text(body,"Δ  ·  "+new Date(before.at),13);
            table.append("Δ\t").append(new Date(before.at)).append('\n');
        }
        for(String name:p.values.keySet()){
            double value=p.values.get(name);
            String unit=p.units.get(name);
            String current=format(value)+(Double.isFinite(value)?unit:"");
            String change="";
            Double old=before==null?null:before.values.get(name);
            if(old!=null&&Double.isFinite(old)&&Double.isFinite(value)&&unit.equals(before.units.get(name))){
                double delta=value-old;
                change="Δ "+(delta>0?"+":"")+format(delta)+(unit.equals("%")?" pp":unit);
            }
            LinearLayout row=line(a,true);body.addView(row);pad(row,9,8);
            row.addView(label(a,name,14,ink(a),false),flex());
            TextView cell=label(a,current+(change.isEmpty()?"":"\n"+change),14,blue(a),true);
            cell.setGravity(Gravity.END);row.addView(cell,flex());
            if(body.getChildCount()%2==0)surface(row,tint(a),10,false);
            table.append(name).append('\t').append(current).append('\t').append(change).append('\n');
        }
        Ui.text(body,a.getResources().getStringArray(R.array.path_tips)[module.ordinal()],14);
        Ui.text(body,module.description(a),13);
        if(before!=null)secondary(Ui.button(body,a.getString(R.string.power_mark_clear),v->{
            marks.remove(a);v.setEnabled(false);Toast.makeText(a,R.string.studio_saved,Toast.LENGTH_SHORT).show();
        }));
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(module.title(a)).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null);
        if(!p.values.isEmpty()){
            b.setPositiveButton(R.string.field_base,(d,w)->marks.put(a,p));
            b.setNeutralButton(R.string.field_copy,(d,w)->Desk.copyReport(a,module.title(a),table.toString()));
        }
        AlertDialog dialog=b.create();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
}