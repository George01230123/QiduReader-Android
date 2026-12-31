// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import com.google.re2j.Pattern;
import com.google.re2j.Matcher;

/** Compile a closed subset of Legado string expressions. No host objects or dynamic calls. */
final class RuleExpression {
    interface Step { String apply(String input); }
    private final List<Step> steps=new ArrayList<>();
    private final String code;
    private int pos;
    final String selector;
    private String fixedOrigin;
    void checkHost(String host)throws Source.Invalid{
        if(fixedOrigin!=null)Source.url(RuleCompat.secure(fixedOrigin),host);
    }
    private void noteOrigin(String prefix){
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i)^(?:https?:)?//[^/?#]+/").matcher(prefix);
        if(m.find())fixedOrigin=m.group();
    }
    private static final java.util.regex.Pattern GUARDED=java.util.regex.Pattern.compile(
        "(?:var|let|const)\\s+(\\w+)\\s*=\\s*(/[^\\n]{1,192}/i?)\\.test\\(result\\)\\s*\\?\\s*result\\s*:\\s*(?:''|\"\")\\s*;\\s*\\1;?");
    private static final java.util.regex.Pattern CAPTURE=java.util.regex.Pattern.compile(
        "(?s)(?:(?:var|let|const)\\s+)?([A-Za-z_]\\w*)\\s*=\\s*result(\\.match\\(/[^\\n]{1,192}/i?\\)\\[\\d+\\])\\s*[;\\n]+\\s*(.*)");
    private static final java.util.regex.Pattern DIVISION=java.util.regex.Pattern.compile(
        "(?s)(?:(?:var|let|const)\\s+)?([A-Za-z_]\\w*)\\s*=\\s*(?:parseInt|Math.floor)\\(\\s*([A-Za-z_]\\w*)\\s*/\\s*([1-9]\\d{0,6})\\s*\\)\\s*[;\\n]+\\s*(.*)");
    private RuleExpression(String base,String capture,String variable,String tail)throws Source.Invalid{
        this(base,"result"+capture);
        java.util.regex.Matcher division=DIVISION.matcher(tail);
        String quotient=null;int divisor=1;
        if(division.matches()){
            if(!division.group(2).equals(variable)||division.group(1).equals(variable))throw invalid();
            quotient=division.group(1);divisor=Integer.parseInt(division.group(3));tail=division.group(4);
        }
        RuleExpression tokens=new RuleExpression(tail);
        List<String> pieces=new ArrayList<>();
        do{
            if(pieces.size()>=16)throw invalid();
            if(tokens.quoted()){
                String part=tokens.literal();
                if(part.contains("{")||part.contains("}")||part.indexOf('\0')>=0)throw invalid();
                pieces.add(part);
            }else if(tokens.take(variable))pieces.add("\0id");
            else if(quotient!=null&&tokens.take(quotient))pieces.add("\0q");
            else throw invalid();
        }while(tokens.take("+"));
        tokens.take(";");tokens.space();if(tokens.pos!=tail.length())throw invalid();
        noteOrigin(pieces.get(0));
        final int by=divisor;
        steps.add(v->{
            if(v.length()>2048)return "";
            StringBuilder out=new StringBuilder();
            for(String piece:pieces){
                if(piece.equals("\0id"))out.append(v);
                else if(piece.equals("\0q")){
                    if(!v.matches("[0-9]{1,15}"))return "";
                    out.append(Long.parseLong(v)/by);
                }else out.append(piece);
            }
            return out.toString();
        });
    }
    private RuleExpression(String raw){code=raw;selector="";}
    static RuleExpression address(String rule)throws Source.Invalid{
        String code=rule.trim();
        if(code.startsWith("@js:"))code=code.substring(4).trim();
        else if(code.startsWith("<js>")&&code.endsWith("</js>"))code=code.substring(4,code.length()-5).trim();
        else return null;
        if(code.length()>1024)throw invalid();
        if(!code.contains("baseUrl"))throw invalid();
        code=code.replaceFirst("^result\\s*=\\s*","").replaceFirst("^url\\s*=\\s*baseUrl\\s*[;\\n]+\\s*([A-Za-z_]\\w*)\\s*=\\s*url\\.","$1=result.");
        if(code.startsWith("baseUrl."))code="result"+code.substring(7);
        return parse("href@js:"+code,"href");
    }
    static Source.Invalid invalid(){return new Source.Invalid("暂不支持此 JS 表达式，仅支持字符串拼接、提取及清理");}
    static RuleExpression parse(String raw,String suffix)throws Source.Invalid{
        String low=raw.toLowerCase(Locale.ROOT);
        int start=low.indexOf("@js:"),tag=low.indexOf("<js>");
        if(start<0&&tag<0)return null;
        if(start>=0&&tag>=0||suffix.isEmpty())throw invalid();
        if(tag>=0){
            if(!low.endsWith("</js>"))throw invalid();
            start=tag;raw=raw.substring(0,raw.length()-5);
        }
        String base=raw.substring(0,start).trim();
        if(base.isEmpty()||base.contains("||"))throw invalid();
        String script=raw.substring(start+4).trim();
        java.util.regex.Matcher binding=CAPTURE.matcher(script);
        if(binding.matches())return new RuleExpression(base,binding.group(2),binding.group(1),binding.group(3));
        java.util.regex.Matcher guard=GUARDED.matcher(script);
        if(guard.matches()){
            RuleExpression branch=new RuleExpression(base,guard.group(2),true);
            return branch;
        }
        if(script.matches("\\[['\"][^'\"\\[\\]]{1,160}['\"],\\s*result\\]\\.join\\(['\"]['\"]\\);?"))
            script=script.substring(1,script.indexOf(','))+"+result";
        return new RuleExpression(base,script);
    }
    private RuleExpression(String base,String test,boolean guarded)throws Source.Invalid{
        selector=base;code=test;Pattern p=regex();if(pos!=test.length())throw invalid();
        steps.add(v->p.matcher(v).find()?v:"");
    }
    private RuleExpression(String base,String script)throws Source.Invalid{
        selector=base;code=script;
        String prefix="",suffix="";
        if(quoted()){prefix=literal();need("+");}
        if(!take("String(result)")&&!take("[result].join('')"))need("result");
        while(take(".")){
            if(steps.size()>=20)throw invalid();
            if(take("trim()"))steps.add(String::trim);
            else if(take("toLowerCase()"))steps.add(v->v.toLowerCase(Locale.ROOT));
            else if(take("toUpperCase()"))steps.add(v->v.toUpperCase(Locale.ROOT));
            else if(take("match(")){
                Pattern pattern=regex();need(")");need("[");
                int group=number();need("]");
                if(group>pattern.matcher("").groupCount())throw invalid();
                steps.add(v->{Matcher m=pattern.matcher(v);return m.find()?m.group(group):null;});
            }else if(take("replace(")){
                Pattern pattern=quoted()?Pattern.compile(Pattern.quote(literal())):regex();
                boolean global=take("g");need(",");
                if(take("java.toNumChapter(result)")){
                    need(")");
                    if(!global||!pattern.pattern().matches("第\\(\\[[零一二两三四五六七八九十百千万〇]+\\]\\+\\)章"))throw invalid();
                    steps.add(v->{
                        Matcher m=pattern.matcher(v);StringBuilder out=new StringBuilder();int last=0;
                        while(m.find()){
                            int number=Source.chapterNumber(m.group(1));
                            out.append(v,last,m.start());
                            if(number<1)out.append(m.group());else out.append("第").append(number).append("章");
                            last=m.end();
                        }
                        return out.append(v,last,v.length()).toString();
                    });
                    continue;
                }
                String sub=literal();need(")");
                RuleCompat.Cleanup.checkGroups(sub,pattern);
                if(sub.length()>80||pattern.matcher("").find())throw invalid();
                steps.add(v->{
                    Matcher m=pattern.matcher(v);int i=0;
                    StringBuilder b=new StringBuilder();
                    while(m.find()){
                        b.append(v,i,m.start());RuleCompat.Cleanup.append(b,sub,m);i=m.end();
                        if(b.length()>160000)return null;
                        if(!global)break;
                    }
                    return b.append(v,i,v.length()).toString();
                });
            }else if(take("substring(")){
                int from=number(),to=take(",")?number():Integer.MAX_VALUE;need(")");
                if(from>to)throw invalid();
                steps.add(v->v.substring(Math.min(from,v.length()),Math.min(to,v.length())));
            }else throw invalid();
        }
        if(take("+"))suffix=literal();
        take(";");space();
        if(code.startsWith("##",pos)){
            RuleCompat.Cleanup tail=new RuleCompat.Cleanup(code.substring(pos+2));
            steps.add(tail::apply);pos=code.length();
        }
        if(pos!=code.length()||(prefix+suffix).matches("(?s).*[{}].*"))throw invalid();
        noteOrigin(prefix);
        String a=prefix,b=suffix;
        if(!a.isEmpty()||!b.isEmpty())steps.add(v->a+v+b);
    }
    String apply(String value){
        for(Step step:steps){
            if(value==null||value.isEmpty()||value.length()>160000)return "";
            value=step.apply(value);
        }
        return value==null||value.length()>160000?"":value;
    }
    private void space(){while(pos<code.length()&&Character.isWhitespace(code.charAt(pos)))pos++;}
    private boolean take(String token){space();if(!code.startsWith(token,pos))return false;pos+=token.length();return true;}
    private void need(String token)throws Source.Invalid{if(!take(token))throw invalid();}
    private int number()throws Source.Invalid{
        space();int start=pos;
        while(pos<code.length()&&code.charAt(pos)>='0'&&code.charAt(pos)<='9')pos++;
        if(start==pos||pos-start>5)throw invalid();
        return Integer.parseInt(code.substring(start,pos));
    }
    private boolean quoted(){space();return pos<code.length()&&"'\"".indexOf(code.charAt(pos))>=0;}
    private String literal()throws Source.Invalid{
        if(!quoted())throw invalid();
        char end=code.charAt(pos++);StringBuilder out=new StringBuilder();
        while(pos<code.length()){
            char c=code.charAt(pos++);
            if(c==end)return out.toString();
            if(c=='\\'){
                if(pos==code.length())throw invalid();
                c=code.charAt(pos++);
                int i="nrt".indexOf(c);
                if(i>=0)c="\n\r\t".charAt(i);
                else if("\\/:'\"".indexOf(c)<0)throw invalid();
            }
            out.append(c);
        }
        throw invalid();
    }
    private Pattern regex()throws Source.Invalid{
        need("/");int start=pos;
        while(pos<code.length()){
            char c=code.charAt(pos++);
            if(c=='\\'){pos++;continue;}
            if(c!='/')continue;
            String expr=code.substring(start,pos-1).replace("\\/","/");
            if(expr.length()>192||expr.isEmpty()||expr.replace("\\{","").contains("{")||expr.replace("\\}","").contains("}"))throw invalid();
            try{return Pattern.compile(expr,take("i")?Pattern.CASE_INSENSITIVE:0);}
            catch(RuntimeException e){throw invalid();}
        }
        throw invalid();
    }
}
