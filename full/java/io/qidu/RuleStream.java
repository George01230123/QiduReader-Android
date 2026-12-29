// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import org.json.JSONObject;

/** Validate the whole document, retaining only one candidate and the bounded import preview. */
final class RuleStream {
    static final int MAX_BYTES=64*1024*1024;
    private static final int MAX_RULE_CHARS=128*1024;
    private static final int MAX_PREVIEW=2*1024*1024;
    static final class Result {
        final LinkedHashMap<String,Source> good=new LinkedHashMap<>();
        int total;
        long transferredBytes,transferMillis;
        String reason="";
        private int used=2;

        void accept(String text){
            if(text==null){skip("单条书源过大");return;}
            Source candidate;
            try{candidate=new Source(new JSONObject(text));}
            catch(Exception e){skip(e instanceof Source.Invalid?e.getMessage():"书源缺少必需字段");return;}
            Source old=good.get(candidate.id);
            int next=used+size(candidate)-size(old);
            if((old==null&&good.size()>=2000)||next>MAX_PREVIEW){
                reason="预览已达 2000 条或 2 MiB 上限，超出的规则已跳过";
                return;
            }
            good.put(candidate.id,candidate);
            used=next;
        }
        private int size(Source source){
            return source==null?0:source.raw.getBytes(StandardCharsets.UTF_8).length+1;
        }
        void skip(String why){if(reason.isEmpty())reason=why;}
    }
    private final Reader reader;
    private final char[] buffer=new char[8192];
    private int position,count,ch;
    private StringBuilder current;
    private RuleStream(InputStream in){
        InputStream bounded=new FilterInputStream(in){
            int left=MAX_BYTES;
            @Override public int read(byte[] b,int off,int len)throws IOException{
                int n=super.read(b,off,Math.min(len,left+1));
                if(n>left)throw new Source.Invalid("仓库解压后超过 64 MiB，请选择较小的 JSON 文件");
                if(n>0)left-=n;
                return n;
            }
        };
        reader=new InputStreamReader(bounded,StandardCharsets.UTF_8.newDecoder());
    }
    static Result read(InputStream in)throws Exception{
        try{return new RuleStream(in).document();}
        catch(CharacterCodingException e){throw new Source.Invalid("仓库 JSON 需要 UTF-8 编码");}
    }
    private Result document()throws IOException{
        Result out=new Result();
        advance();
        take(0xfeff);
        spaces();
        if(ch=='<')throw new Source.Invalid("仓库返回了网页，请使用 JSON 文件直链");
        boolean array=take('[');
        spaces();
        if(!array&&ch!='{')throw invalid();
        if(!array||ch!=']'){
            do{
                spaces();
                if(++out.total>20000)throw new Source.Invalid("仓库超过 20000 条，请选择较小的 JSON 文件");
                boolean object=ch=='{';
                current=object?new StringBuilder():null;
                value(array?1:0);
                if(object)out.accept(current==null?null:current.toString());
                else out.skip("书源条目需要 JSON 对象");
                current=null;
                spaces();
            }while(array&&take(','));
        }
        if(array)require(']');
        spaces();
        if(ch!=-1)throw invalid();
        if(out.total==0)throw new Source.Invalid("书源仓库为空");
        if(out.good.isEmpty())throw new Source.Invalid("仓库中没有兼容的书源。"+out.reason);
        return out;
    }
    private static Source.Invalid invalid(){return new Source.Invalid("仓库 JSON 格式错误或内容不完整");}
    private void advance()throws IOException{
        if(current!=null){
            if(current.length()==MAX_RULE_CHARS)current=null;
            else current.append((char)ch);
        }
        if(position>=count){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            count=reader.read(buffer);
            position=0;
        }
        ch=count<0?-1:buffer[position++];
    }
    private boolean take(int c)throws IOException{
        if(ch!=c)return false;
        advance();
        return true;
    }
    private void require(int c)throws IOException{if(!take(c))throw invalid();}
    private void spaces()throws IOException{
        while(ch==' '||ch=='\r'||ch=='\n'||ch=='\t')advance();
    }
    private void string()throws IOException{
        require('"');
        while(ch!='"'){
            if(ch<32)throw invalid();
            if(take('\\')){
                if(take('u')){
                    for(int i=0;i<4;i++){
                        if(ch>127||Character.digit(ch,16)<0)throw invalid();
                        advance();
                    }
                    continue;
                }
                if("\"\\/bfnrt".indexOf(ch)<0)throw invalid();
            }
            advance();
        }
        advance();
    }
    private void digits()throws IOException{
        if(ch<'0'||ch>'9')throw invalid();
        do{advance();}while(ch>='0'&&ch<='9');
    }
    private void value(int depth)throws IOException{
        if(ch=='{'||ch=='['){
            if(depth>=20)throw new Source.Invalid("仓库 JSON 嵌套过深");
            boolean object=ch=='{';
            int end=object?'}':']';
            advance();
            spaces();
            if(take(end))return;
            do{
                spaces();
                if(object){string();spaces();require(':');spaces();}
                value(depth+1);
                spaces();
            }while(take(','));
            require(end);
        }else if(ch=='"')string();
        else if(ch=='t'||ch=='f'||ch=='n'){
            String word=ch=='t'?"true":ch=='f'?"false":"null";
            for(int i=0;i<word.length();i++)require(word.charAt(i));
        }else{
            take('-');
            if(!take('0'))digits();
            if(take('.'))digits();
            if(take('e')||take('E')){
                if(!take('+'))take('-');
                digits();
            }
        }
    }
}
