// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.SharedPreferences;
import java.util.*;

final class ReaderSettings {
    private final SharedPreferences prefs;
    private static final String GLOBAL="layout.global",BOOK="layout.book.",PROFILE="layout.profile.";
    ReaderSettings(SharedPreferences prefs){
        this.prefs=prefs;
        if(!prefs.contains(GLOBAL)){
            ReaderStyle initial=new ReaderStyle();
            initial.size=prefs.getInt("size",19);
            initial.titleSize=initial.size+2;
            initial.margin=prefs.getInt("margin",18);
            initial.line=prefs.getInt("line",165);
            initial.theme=prefs.getBoolean("night",false)?"night":prefs.getBoolean("white",false)?"white":"paper";
            prefs.edit().putString(GLOBAL,initial.encode()).apply();
        }
    }
    boolean independent(String key){return key!=null&&prefs.contains(BOOK+key);}
    void independent(String key,boolean enabled,ReaderStyle now){
        if(key==null)return;
        if(enabled)prefs.edit().putString(BOOK+key,now.encode()).apply();
        else prefs.edit().remove(BOOK+key).apply();
    }
    private String slot(String key){return independent(key)?BOOK+key:GLOBAL;}
    ReaderStyle load(String key){return ReaderStyle.decode(prefs.getString(slot(key),null));}
    void save(String key,ReaderStyle value){prefs.edit().putString(slot(key),value.encode()).apply();}
    List<String> profiles(){
        ArrayList<String> names=new ArrayList<>();
        for(String k:prefs.getAll().keySet())if(k.startsWith(PROFILE))names.add(k.substring(PROFILE.length()));
        Collections.sort(names);return names;
    }
    void saveProfile(String name,ReaderStyle value){prefs.edit().putString(PROFILE+name,value.encode()).apply();}
    ReaderStyle profile(String name){return ReaderStyle.decode(prefs.getString(PROFILE+name,null));}
    void deleteProfile(String name){prefs.edit().remove(PROFILE+name).apply();}
}
