package com.often591.modify;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

/** Reserve an insertion point without inflating the themed progress drawables on an idle page. */
final class DeferredProgress {
    private final View slot;
    private final int max;
    private ProgressBar bar;
    private boolean spinning;
    DeferredProgress(LinearLayout box,int max){
        this.max=max;
        slot=new android.widget.Space(box.getContext());
        slot.setVisibility(View.GONE);
        box.addView(slot);
    }
    private ProgressBar ensure(){
        if(bar==null){
            LinearLayout box=(LinearLayout)slot.getParent();
            int index=box.indexOfChild(slot);
            bar=new ProgressBar(box.getContext(),null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(max);
            bar.setIndeterminate(spinning);
            box.removeViewAt(index);
            box.addView(bar,index,new LinearLayout.LayoutParams(-1,-2));
        }
        return bar;
    }
    void setVisibility(int v){if(v==View.VISIBLE||bar!=null)ensure().setVisibility(v);}
    void setIndeterminate(boolean on){spinning=on;if(bar!=null)bar.setIndeterminate(on);}
    void setProgress(int value){setProgress(value,false);}
    void setProgress(int value,boolean animate){
        if(value!=0||bar!=null)ensure().setProgress(value,animate);
    }
}
