package io.qidu;

import android.text.Spannable;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.TextView;

final class ReaderSelection extends TextView {
    private final ForegroundColorSpan foreground;
    ReaderSelection(Main host,int color){super(host);foreground=new ForegroundColorSpan(color);}
    @Override protected void onSelectionChanged(int start,int end){
        super.onSelectionChanged(start,end);
        if(foreground==null||!(getText() instanceof Spannable))return;
        Spannable text=(Spannable)getText();
        text.removeSpan(foreground);
        if(start>=0&&end>=0&&start!=end)
            text.setSpan(foreground,Math.min(start,end),Math.max(start,end),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
}
