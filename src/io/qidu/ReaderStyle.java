// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import org.json.JSONObject;
import org.json.JSONException;

/** Versioned reading preferences. All dimensions are logical units, never screen pixels. */
final class ReaderStyle {
    int size=19;
    int weight=400;
    int line=165;
    int paragraph=6;
    int letter=0;
    int margin=18;
    int vertical=0;
    int indent=0;
    int inset=0;
    int align=0;
    int titleSize=21;
    int titleAlign=0;
    int width=100;
    int overlay=30;
    int dayHour=7;
    int nightHour=19;
    int paper=0xfff7f3e9;
    int ink=0xff282f2b;
    int title=0xff225f50;
    int selection=0xffffffff;
    int highlight=0xff337362;
    String font="default";
    String theme="paper";
    String auto="off";
    String background="";
    String geometry(){
        return font+"/"+weight+"/"+size+"/"+line+"/"+paragraph+"/"+letter+"/"+margin+"/"+vertical+
            "/"+indent+"/"+inset+"/"+align+"/"+titleSize+"/"+titleAlign+"/"+width;
    }
    ReaderStyle copy(){return decode(encode());}
    String encode(){
        try{
            JSONObject o=new JSONObject().put("version",1);
            o.put("size",size);
            o.put("weight",weight);
            o.put("line",line);
            o.put("paragraph",paragraph);
            o.put("letter",letter);
            o.put("margin",margin);
            o.put("vertical",vertical);
            o.put("indent",indent);
            o.put("inset",inset);
            o.put("align",align);
            o.put("titleSize",titleSize);
            o.put("titleAlign",titleAlign);
            o.put("width",width);
            o.put("overlay",overlay);
            o.put("dayHour",dayHour);
            o.put("nightHour",nightHour);
            o.put("paper",paper);
            o.put("ink",ink);
            o.put("title",title);
            o.put("selection",selection);
            o.put("highlight",highlight);
            o.put("font",font);
            o.put("theme",theme);
            o.put("auto",auto);
            o.put("background",background);
            return o.toString();
        }catch(JSONException impossible){throw new IllegalStateException(impossible);}
    }
    static ReaderStyle decode(String data){
        ReaderStyle s=new ReaderStyle();
        if(data==null)return s;
        try{
            JSONObject o=new JSONObject(data);
            if(!o.has("version")&&o.has("fontSize")&&o.has("lineHeight")){
                // Windows settings express width in CSS pixels, not a percentage of the phone.
                o.remove("width");
                if("light".equals(o.optString("theme")))o.put("theme","white");
                if("dark".equals(o.optString("theme")))o.put("theme","night");
            }else if(o.optInt("version")!=1)return s;
            s.size=Math.max(12,Math.min(48,o.optInt("size",o.optInt("fontSize",s.size))));
            s.weight=Math.max(100,Math.min(900,o.optInt("weight",s.weight)));
            s.line=Math.max(100,Math.min(250,o.optInt("line",(int)Math.round(100*o.optDouble("lineHeight",s.line/100.0)))));
            s.paragraph=Math.max(0,Math.min(40,o.optInt("paragraph",s.paragraph)));
            s.letter=Math.max(-5,Math.min(30,o.optInt("letter",s.letter)));
            s.margin=Math.max(0,Math.min(64,o.optInt("margin",s.margin)));
            s.vertical=Math.max(0,Math.min(80,o.optInt("vertical",s.vertical)));
            s.indent=Math.max(0,Math.min(4,o.optInt("indent",s.indent)));
            s.inset=Math.max(0,Math.min(4,o.optInt("inset",s.inset)));
            s.align=Math.max(0,Math.min(2,o.optInt("align",s.align)));
            s.titleSize=Math.max(14,Math.min(52,o.optInt("titleSize",s.titleSize)));
            s.titleAlign=Math.max(0,Math.min(2,o.optInt("titleAlign",s.titleAlign)));
            s.width=Math.max(50,Math.min(100,o.optInt("width",s.width)));
            s.overlay=Math.max(0,Math.min(100,o.optInt("overlay",s.overlay)));
            s.dayHour=Math.max(0,Math.min(23,o.optInt("dayHour",s.dayHour)));
            s.nightHour=Math.max(0,Math.min(23,o.optInt("nightHour",s.nightHour)));
            s.paper=o.optInt("paper",s.paper);
            s.ink=o.optInt("ink",s.ink);
            s.title=o.optInt("title",s.title);
            s.selection=o.optInt("selection",s.selection);
            s.highlight=o.optInt("highlight",s.highlight);
            s.font=o.optString("font",s.font);
            s.theme=o.optString("theme",s.theme);
            s.auto=o.optString("auto",s.auto);
            s.background=o.optString("background",s.background);
        }catch(JSONException ignored){return new ReaderStyle();}
        return s;
    }
}
