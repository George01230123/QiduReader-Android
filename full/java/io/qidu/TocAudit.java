package io.qidu;

import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Numbering is evidence about the order, never a chapter identity. */
final class TocAudit {
    static final String DIGITS="([0-9]{1,8}|[零〇一二两三四五六七八九十百千万]{1,14})";
    static final Pattern VOLUME=Pattern.compile("^(?:第?"+DIGITS+"[卷部篇]|卷"+DIGITS+")\\s*[:：·-]?\\s*");
    static final Pattern LABEL=Pattern.compile("^(?:第?\\s*"+DIGITS+"\\s*[章节回]|章节\\s*"+DIGITS+"(?![0-9])|(?i:chapter)\\s+([0-9]{1,8})(?![0-9])|([0-9]{1,8})$)");
    static final Pattern SUSPECT=Pattern.compile("^第[零〇一二两三四五六七八九十百千万0-9]+[?？�]");
    static String volume(String s){
        Matcher m=VOLUME.matcher(s.trim());
        return m.find()?String.valueOf(Source.chapterNumber(m.group(1)==null?m.group(2):m.group(1))):"";
    }
    static String stripVolume(String s){return VOLUME.matcher(s.trim()).replaceFirst("");}
    static int number(String s){
        Matcher m=LABEL.matcher(stripVolume(s));
        if(m.find())for(int i=1;i<=m.groupCount();i++)if(m.group(i)!=null)return Source.chapterNumber(m.group(i));
        return -1;
    }
    static String subtitle(String s){
        return LABEL.matcher(stripVolume(s)).replaceFirst("").replaceAll("[\\s　:：·，,。！!？?、-]","").toLowerCase(Locale.ROOT);
    }
    final JSONArray rows=new JSONArray();
    final List<String> issues=new ArrayList<>();
    final Set<Integer> abnormal=new TreeSet<>();
    final List<int[]> gaps=new ArrayList<>();
    String grade="A";
    int missing,duplicates,malformed,skipped,moved,notices,confirmed,renumbered;
    static boolean updateNotice(String name){
        return name.trim().matches("(?:今天|今日|明天|明日|今晚|今明)(?:无更|停更|请假|休息|不更新)(?:一天|两天)?[！!。]?");
    }
    static String neighbors(JSONObject left,JSONObject row,JSONObject right)throws Exception{
        JSONArray data=new JSONArray();
        for(JSONObject r:Arrays.asList(left,row,right))data.put(r.getString("url")).put(r.getString("name"));
        return Library.key(data.toString());
    }
    int normal(){return rows.length()-abnormal.size();}
    void issue(String level,String text){
        if(grade.compareTo(level)<0)grade=level;
        if(issues.size()<300)issues.add(text);
    }
    static TocAudit analyze(JSONArray input)throws Exception{
        TocAudit report=new TocAudit();
        // A 2,1,3,4 reversal at a volume boundary otherwise merges two entire volumes.
        for(int i=1;i+3<input.length();i++){
            if(num(input.getJSONObject(i-1))<10||num(input.getJSONObject(i))!=2||
                num(input.getJSONObject(i+1))!=1||num(input.getJSONObject(i+2))!=3||num(input.getJSONObject(i+3))!=4)continue;
            String v=volume(input.getJSONObject(i).optString("name"));
            if(!v.equals(volume(input.getJSONObject(i+1).optString("name")))||
                !v.equals(volume(input.getJSONObject(i+2).optString("name")))||
                !v.equals(volume(input.getJSONObject(i+3).optString("name"))))continue;
            JSONArray fixed=new JSONArray();
            for(int j=0;j<input.length();j++)fixed.put(input.get(j==i?i+1:j==i+1?i:j));
            input=fixed;
            report.moved+=2;
            report.issue("B","第 "+(i+1)+"、"+(i+2)+" 行卷首页次序为 2、1、3、4，已调整为 1、2、3、4");
        }
        Map<String,Integer> links=new HashMap<>();
        List<Integer> group=new ArrayList<>();
        String volume="";
        Map<String,Integer> unnumbered=new HashMap<>();
        int previous=-1;
        Set<Integer> conflicts=new HashSet<>();
        for(int i=0;i<input.length();i++){
            JSONObject row=input.getJSONObject(i);
            String name=row.getString("name"),url=row.getString("url");
            int at=report.rows.length();
            Integer old=links.putIfAbsent(url,at);
            if(old!=null){
                report.duplicates++;report.skipped++;
                boolean conflict=!report.rows.getJSONObject(old).getString("name").equals(name);
                report.issue(conflict?"C":"B","第 "+(i+1)+" 行链接重复"+(conflict?"且标题冲突":"")+" · "+name);
                if(conflict)conflicts.add(old);
                continue;
            }
            report.rows.put(row);
            int n=number(name);
            String v=volume(name);
            boolean restart=n==1&&previous>1&&nextNumber(input,i)==2;
            if((!v.isEmpty()&&!v.equals(volume))||restart){
                report.section(group);group.clear();unnumbered.clear();previous=-1;
                if(!v.isEmpty())volume=v;
            }
            if(n>=0){group.add(at);previous=n;}
            else if(unnumbered.putIfAbsent(name,at)!=null){
                if(updateNotice(name)){report.notices++;continue;}
                report.duplicates++;report.abnormal.add(at);report.abnormal.add(unnumbered.get(name));
                report.issue("C","同名不同链接 · "+name+"，保留两条");
            }
            else if(name.contains("�")||SUSPECT.matcher(name).find()){
                report.malformed++;report.abnormal.add(at);report.issue("C","标题解析异常 · "+name);
            }
        }
        report.section(group);
        for(int i=0;i<report.rows.length();i++)
            if(conflicts.contains(links.get(report.rows.getJSONObject(i).getString("url"))))report.abnormal.add(i);
        return report;
    }
    private static int nextNumber(JSONArray a,int i)throws Exception{
        for(int p=i+1;p<a.length()&&p<=i+6;p++){
            int n=number(a.getJSONObject(p).getString("name"));
            if(n>=0)return n;
        }
        return -1;
    }
    void section(List<Integer> places)throws Exception{
        if(places.isEmpty())return;
        int size=places.size();
        Map<Integer,Integer> count=new HashMap<>();
        Map<String,Integer> titles=new HashMap<>();
        ArrayList<JSONObject> numbered=new ArrayList<>();
        int down=0,up=0,last=-1;
        for(int p:places){
            JSONObject row=rows.getJSONObject(p);numbered.add(row);
            int n=number(row.getString("name"));
            count.merge(n,1,Integer::sum);
            if(last>=0){if(n<last)down++;else if(n>last)up++;}
            last=n;
        }
        if(down>0&&up==0&&count.size()==size&&(size>=3||last==1))Collections.reverse(numbered);
        // Move only a unique delayed chapter with both neighbours in this volume.
        for(int i=1;i<size;i++){
            int before=num(numbered.get(i-1)),after=num(numbered.get(i));
            if(after-before!=2||count.getOrDefault(before+1,0)!=1)continue;
            for(int k=i+1;k<Math.min(size,i+33);k++){
                if(num(numbered.get(k))!=before+1)continue;
                if(k+1<size&&num(numbered.get(k+1))!=num(numbered.get(k-1))+1)break;
                JSONObject found=numbered.remove(k);numbered.add(i,found);
                moved++;abnormal.add(places.get(i));
                issue("B","第 "+(before+1)+" 章原在第 "+(places.get(k)+1)+" 行，已移至 "+before+" 与 "+after+" 之间");
                break;
            }
        }
        last=-1;
        Set<Integer> seenNumbers=new HashSet<>();
        int high=0;
        TreeSet<Integer> numbers=new TreeSet<>(count.keySet());
        for(int i=0;i<size;i++){
            int p=places.get(i),n=num(numbered.get(i));
            JSONObject row=numbered.get(i);rows.put(p,row);
            String name=row.getString("name");
            Integer prior=titles.putIfAbsent(name,p);
            if(prior!=null||count.get(n)>1){
                if(!seenNumbers.add(n))duplicates++;
                abnormal.add(p);
                issue("C","第 "+(p+1)+" 行 · "+name+" 编号或标题重复，链接不同，已保留");
            }
            if(i==0&&n>1){
                issue("B","本段从第 "+n+" 章开始，无法确定此前是否有章节");abnormal.add(p);
            }
            if(row.has("numberOriginal"))renumbered++;
            if(i>0&&i+1<size&&n==last+2&&last==high&&num(numbered.get(i+1))==n+1
                &&row.has("checkedJump")&&row.optString("checkedJump").equals(neighbors(numbered.get(i-1),row,numbered.get(i+1)))){
                confirmed++;
            }else if(i>0&&n>last+1&&n>high){
                int from=Math.max(high,last)+1;
                int left=places.get(i-1);
                boolean gap=false;
                while(from<n){
                    Integer next=numbers.ceiling(from);
                    if(next>from){
                        int absent=next-from;
                        missing+=(int)Math.min(absent,Integer.MAX_VALUE-(long)missing);
                        gap=true;
                        issue(absent>1?"C":"B","第 "+(left+1)+"、"+(p+1)+" 行 · "+last+" → "+n+"，未识别到编号 "+from+(next==from+1?"":" 至 "+(next-1))+(p-left>1?"，中间有无编号条目":""));
                    }
                    from=next+1;
                }
                if(gap){
                    abnormal.add(left);abnormal.add(p);
                    if(last==high&&n-last<=51&&numbers.higher(last)==n)gaps.add(new int[]{left,p});
                }
            }else if(i>0&&n<last){
                abnormal.add(p);issue("C","第 "+(p+1)+" 行 · "+last+" → "+n+"，顺序待核对，保留原顺序");
            }
            high=Math.max(high,n);last=n;
        }
    }
    String summary(){
        return grade+" 级 · 有效目录 "+rows.length()+" 条 · 正常 "+normal()+" 条\n疑似缺号 "+missing+" · 重复编号或链接 "+duplicates+" · 解析异常 "+malformed+" · 已纠正错位 "+moved
            +(confirmed+renumbered+notices==0?"":"\n人工核实跳号 "+confirmed+" · 校正重号 "+renumbered+" · 同名更新通知 "+notices);
    }
    static int num(JSONObject row){return number(row.optString("name"));}
}
