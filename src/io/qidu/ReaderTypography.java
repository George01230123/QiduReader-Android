// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.graphics.*;
import android.graphics.text.LineBreaker;
import android.text.*;
import android.text.style.*;
import android.view.Gravity;
import android.widget.TextView;

/** Layout attributes are shared by the reader and its preview. Never insert characters. */
final class ReaderTypography {
    static void bind(Main m,TextView v,boolean heading,int width){
        ReaderStyle s=m.style;
        v.setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE);
        v.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        v.setTextSize(heading?s.titleSize:s.size);
        v.setTypeface(m.fonts.face(s.font,heading?Math.max(600,s.weight):s.weight));
        v.setTextColor(heading?m.palette[2]:m.ink);
        v.setHighlightColor(m.palette[4]);
        v.setIncludeFontPadding(true);
        v.setLetterSpacing(s.letter/100f);
        // Target line height is relative to the em, rather than the font-specific ascent.
        Paint.FontMetricsInt metrics=v.getPaint().getFontMetricsInt();
        float extra=s.line*v.getTextSize()/100f-(metrics.descent-metrics.ascent);
        v.setLineSpacing(Math.max(extra,-v.getTextSize()*.25f),1f);
        int align=heading?s.titleAlign:s.align;
        v.setGravity(Gravity.TOP|(align==1?Gravity.CENTER_HORIZONTAL:heading&&align==2?Gravity.RIGHT:Gravity.LEFT));
        v.setJustificationMode(!heading&&align==2?LineBreaker.JUSTIFICATION_MODE_INTER_WORD:LineBreaker.JUSTIFICATION_MODE_NONE);
        int inset=heading?0:Math.min(Math.round(s.inset*v.getTextSize()),width/4);
        int gap=m.dp(s.paragraph);
        v.setPadding(inset,heading?m.dp(20):gap/2,0,heading?m.dp(10):gap-gap/2);
    }
    static CharSequence format(CharSequence raw,boolean continuation,int indent,int gap){
        if(indent==0&&(gap==0||TextUtils.indexOf(raw,'\n')<0))return raw;
        SpannableString text=new SpannableString(raw);
        for(int start=0;start<text.length();){
            int nl=TextUtils.indexOf(text,'\n',start);
            int end=nl<0?text.length():nl+1;
            if(indent>0&&(start>0||!continuation)&&text.charAt(start)!='\n'&&!Character.isWhitespace(text.charAt(start)))
                text.setSpan(new LeadingMarginSpan.Standard(indent,0),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if(nl>=0&&gap>0)text.setSpan(new ParagraphGap(gap),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start=end;
        }
        return text;
    }
    private static final class ParagraphGap implements LineHeightSpan {
        final int gap;
        ParagraphGap(int gap){this.gap=gap;}
        public void chooseHeight(CharSequence text,int start,int end,int spanStart,int line,Paint.FontMetricsInt fm){
            if(end>start&&text.charAt(end-1)=='\n'){fm.descent+=gap;fm.bottom+=gap;}
        }
    }
    static int indent(Main m,TextView v,int width){
        return Math.max(0,Math.min(Math.round(m.style.indent*v.getTextSize()),width-v.getPaddingLeft()-Math.round(2*v.getTextSize())));
    }
}
