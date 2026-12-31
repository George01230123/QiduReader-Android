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
    static final int MAX_PREVIEW=16*1024*1024;
    static final class Result {
        final LinkedHashMap<String,Source> good=new LinkedHashMap<>();
        final LinkedHashMap<String,Integer> skipped=new LinkedHashMap<>();
        int total;
        long transferredBytes,transferMillis;
        String reason="";
        private int used=2;

        void accept(String text){
            if(text==null){skipAs("单条规则过大","单条书源过大");return;}
            Source candidate;
            try{
                JSONObject raw=new JSONObject(text);
                if(raw.optInt("bookSourceType",0)!=0){skipAs("非小说类型","仅导入小说书源");return;}
                candidate=new Source(raw);
            }catch(Exception e){
                String why=e instanceof Source.Invalid?e.getMessage():"书源缺少必需字段";
                String group=why.contains("HTTPS")?"非 HTTPS 或跨域地址":why.contains("搜索仅")?"搜索或静态请求配置不支持":(why.contains("固定文字")||why.contains("清理表达式"))?"文本清理表达式不支持":why.contains("JSONPath")?"JSON 路径不支持":why.contains("脚本")||why.contains("登录")?"脚本库、登录或动态操作不支持":why.contains("选择器")||why.contains("取值")||why.contains("规则")?"选择器或提取语法不支持":"缺少字段或格式不符";
                skipAs(group,why);return;
            }
            Source old=good.get(candidate.id);
            int next=used+size(candidate)-size(old);
            if((old==null&&good.size()>=Library.MAX_SOURCES)||next>MAX_PREVIEW){
                reason="预览已达 5000 条或 16 MiB 上限，超出的规则已跳过";
                count("超过预览上限");
                return;
            }
            if(old!=null)count("重复书源");
            good.put(candidate.id,candidate);
            used=next;
        }
        private int size(Source source){
            return source==null?0:source.raw.getBytes(StandardCharsets.UTF_8).length+1;
        }
        private void count(String category){skipped.put(category,skipped.getOrDefault(category,0)+1);}
        private void skipAs(String category,String why){count(category);if(reason.isEmpty())reason=why;}
        void skip(String why){skipAs("单条规则过大或条目格式不符",why);}
        String skipSummary(){StringBuilder text=new StringBuilder();for(java.util.Map.Entry<String,Integer> entry:skipped.entrySet())text.append(entry.getKey()).append("：").append(entry.getValue()).append(" 条\n");return text.toString();}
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
    // Keep single-object registry backups on the existing bounded importer.
    static boolean startsWithArray(BufferedInputStream input)throws IOException{
        input.mark(8192);
        try{
            int c=input.read();
            if(c==0xef && input.read()==0xbb && input.read()==0xbf)c=input.read();
            for(int i=0;i<8188;i++){
                if(c!=' ' && c!=9 && c!=10 && c!=13)return c=='[';
                c=input.read();
            }
            return false;
        }finally{input.reset();}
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
