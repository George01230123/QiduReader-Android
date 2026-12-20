// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.*;
import java.nio.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import javax.xml.XMLConstants;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

class Book implements Serializable {
 static final long serialVersionUID=1;
 static class Row implements Serializable {
  int start,len,level;
  String image,source;
  ArrayList<Mark> marks;
 }
 static class Mark implements Serializable {
  int a,b; String type;
  Mark(int a,int b,String type){this.a=a;this.b=b;this.type=type;}
 }
 String name,encoding,resource;
 ArrayList<Row> rows=new ArrayList<>();
 LinkedHashMap<Integer,String> toc=new LinkedHashMap<>();
 HashMap<String,Integer> links=new HashMap<>();
 int length;
 transient OutputStream out;
 transient RandomAccessFile data;
 transient ZipFile zip;
 transient long expanded;
 static final Pattern title=Pattern.compile("(?i)[ \\t　]*(第[ \\t　]*[零〇一二三四五六七八九十百千万两\\d]{1,12}[ \\t　]*[章节卷回部篇集][^\\r\\n]{0,60}|(序章|楔子|引子|前言|尾声|后记|番外)[^\\r\\n]{0,40}|chapter[ \\t]+\\d+[^\\r\\n]{0,60})[ \\t]*\\r?\\n?");
 static boolean candidate(CharSequence s){
  for(int i=0;i<s.length();i++){
   char c=s.charAt(i);
   if(c!=' '&&c!='\t'&&c!='　')return "第序楔引前尾后番Cc".indexOf(c)>=0;
  }
  return false;
 }
 static boolean isHeading(String line){
  return line.length()<128&&candidate(line)&&title.matcher(line).matches()&&!line.contains("。")&&!line.contains("！")&&!line.contains("？")&&!line.contains("；");
 }
 static void checkName(String name)throws IOException{
  String lower=name.toLowerCase(Locale.ROOT);
  if(!lower.endsWith(".txt")&&!lower.endsWith(".epub"))throw new IOException("仅支持 TXT 和 EPUB 文件");
 }
 static Book build(File dir,String name,String enc)throws Exception{
  File raw=new File(dir,"raw");
  checkName(name);
  String format=name.toLowerCase(Locale.ROOT);
  String selected=enc;
  if(selected==null&&!format.endsWith(".epub"))try(InputStream probe=new FileInputStream(raw)){if(probe.read()!=80||probe.read()!=75)selected=detect(raw);}
  if("UTF-8-BOM".equals(selected))return buildOnce(dir,name,"UTF-8");
  try{return buildOnce(dir,name,selected);}
  catch(CharacterCodingException malformed){
   if(enc!=null||!"UTF-8".equals(selected))throw malformed;
   try{return buildOnce(dir,name,"GB18030");}
   catch(Exception fallback){malformed.addSuppressed(fallback);throw malformed;}
  }
 }
 static Book buildOnce(File dir,String name,String enc)throws Exception{
  Book b=new Book(); b.name=name;
  File raw=new File(dir,"raw");
  try(OutputStream out=new BufferedOutputStream(new FileOutputStream(new File(dir,"text")))){
   b.out=out;
   try(InputStream in=new FileInputStream(raw)){
    if(in.read()==80 && in.read()==75 && in.read()==3 && in.read()==4) {
     try(ZipFile z=new ZipFile(raw)){b.zip=z;b.epub();}
    }else if(name.toLowerCase(Locale.ROOT).endsWith(".epub"))throw new IOException("EPUB 压缩包损坏");
    else b.txt(raw,enc);
   }
  }
  if(b.rows.isEmpty())throw new IOException("没有可读正文");
  try(ObjectOutputStream o=new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(new File(dir,"index"))))){o.writeObject(b);}
  return b;
 }
 static Book open(File dir)throws Exception{
  Book b;
  try(ObjectInputStream in=new ObjectInputStream(new BufferedInputStream(new FileInputStream(new File(dir,"index"))))){b=(Book)in.readObject();}
  b.data=new RandomAccessFile(new File(dir,"text"),"r");
  b.chapters=tocRows(b.toc);
  if(b.data.length()!=2L*b.length){b.close();throw new IOException("正文缓存不完整");}
  if(b.encoding==null)try{b.zip=new ZipFile(new File(dir,"raw"));}catch(IOException e){b.close();throw e;}
  return b;
 }
 synchronized void close(){try{if(data!=null)data.close();if(zip!=null)zip.close();}catch(Exception ignored){}}
 static boolean safeImageDimensions(int width,int height){return width>0&&height>0&&(long)width*height<=20000000L;}
 static int imageSampleSize(int width,int height,int maxWidth,int maxHeight){
  double ratio=Math.max(width/(double)maxWidth,height/(double)maxHeight);int sample=1;
  while(sample<=Integer.MAX_VALUE/2&&sample<ratio)sample*=2;
  return sample;
 }
 transient int[] chapters;
 static int[] tocRows(Map<Integer,String> titles){
  int[] rows=new int[titles.size()];int i=0;
  for(int index:titles.keySet())rows[i++]=index;
  Arrays.sort(rows);return rows;
 }
 int chapterIndex(int row){
  int p=Arrays.binarySearch(chapters,row);
  return p>=0?p:-p-2;
 }
 // Keep a small window over the private UTF-16 file for sequential reads.
 transient byte[] window;
 transient int windowStart,windowEnd;
 synchronized String read(int i)throws IOException{
  Row r=rows.get(i);
  if(window==null)window=new byte[32768];
  if(r.len<=window.length/2){
   if(r.start<windowStart||r.start+r.len>windowEnd){
    int start=Math.max(0,r.start-2048);
    start=Math.max(start,r.start+r.len-window.length/2);
    int end=Math.min(length,start+window.length/2);
    windowEnd=0;data.seek(2L*start);data.readFully(window,0,2*(end-start));
    windowStart=start;windowEnd=end;
   }
   return new String(window,2*(r.start-windowStart),2*r.len,StandardCharsets.UTF_16LE);
  }
  byte[] bytes=new byte[2*r.len];data.seek(2L*r.start);data.readFully(bytes);return new String(bytes,"UTF-16LE");
 }
 int find(int offset){
  if(offset<0||offset>=length)return -1;
  int a=0,b=rows.size();
  while(a+1<b){int m=(a+b)/2;if(rows.get(m).start<=offset)a=m;else b=m;}
  return a;
 }
 void add(String s,int level,String image,ArrayList<Mark> marks)throws IOException{
  if(s.isEmpty())return;
  if(s.length()>4096&&image==null){
   for(int a=0;a<s.length();){
    int end=Math.min(a+3072,s.length());
    if(end<s.length()&&Character.isHighSurrogate(s.charAt(end-1)))end--;
    ArrayList<Mark> portion=null;
    if(marks!=null)for(Mark mark:marks)if(mark.a<end&&mark.b>a){
     if(portion==null)portion=new ArrayList<>();
     portion.add(new Mark(Math.max(0,mark.a-a),Math.min(end,mark.b)-a,mark.type));
    }
    add(s.substring(a,end),level,null,portion);a=end;
   }
   return;
  }
  if((long)length+s.length()>150000000L||rows.size()>=250000)throw new IOException("书籍超出当前容量限制");
  Row r=new Row();r.start=length;r.len=s.length();r.level=level;r.image=image;r.marks=marks;r.source=resource;
  rows.add(r);length+=r.len;out.write(s.getBytes("UTF-16LE"));
 }
 static String detect(File raw)throws Exception{
  byte[] sample=new byte[65536]; int n;
  try(InputStream in=new FileInputStream(raw)){n=0;while(n<sample.length){int r=in.read(sample,n,sample.length-n);if(r<0)break;if(r==0)continue;n+=r;}}
  if(n>=5&&new String(sample,0,5,StandardCharsets.US_ASCII).equals("%PDF-"))throw new IOException("暂不支持 PDF");
  if(n<1)throw new IOException("空文件");
  if(n>=3&&sample[0]==-17&&sample[1]==-69&&sample[2]==-65)return "UTF-8-BOM";
  if(n>=2&&sample[0]==-1&&sample[1]==-2)return "UTF-16LE";
  if(n>=2&&sample[0]==-2&&sample[1]==-1)return "UTF-16BE";
  for(int i=0;i<n;i++)if(sample[i]==0)throw new IOException("请选择 TXT 或 EPUB");
  return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(sample,0,n),CharBuffer.allocate(n),n==raw.length()).isError()?"GB18030":"UTF-8";
 }
 void txt(File raw,String enc)throws Exception{
  encoding=enc==null?detect(raw):enc;
  try(Reader in=new BufferedReader(new InputStreamReader(new FileInputStream(raw),Charset.forName(encoding).newDecoder()),65536)){
   StringBuilder line=new StringBuilder(),block=new StringBuilder();
   boolean first=true,continued=false,visible=false;
   char[] chunk=new char[32768];
   for(int n;(n=in.read(chunk))!=-1;){
    int begin=0;
    if(first){first=false;if(chunk[0]==0xfeff)begin=1;}
    for(int x=begin;x<n;x++){
     char c=chunk[x];
     if(c==0)throw new IOException("正文包含二进制数据");
     if(!visible&&!Character.isWhitespace(c))visible=true;
     if(c!='\n'&&(line.length()+x-begin+1<1536||Character.isHighSurrogate(c)||c=='\r'))continue;
     line.append(chunk,begin,x-begin+1);
     begin=x+1;
     boolean h=!continued&&line.length()<128&&candidate(line)&&isHeading(line.toString());
     if(h||block.length()+line.length()>1536){add(block.toString(),0,null,null);block.setLength(0);}
     if(h){toc.put(rows.size(),line.toString().trim());add(line.toString(),1,null,null);}
     else block.append(line);
     line.setLength(0);continued=c!='\n';
    }
    line.append(chunk,begin,n-begin);
   }
   if(!visible)throw new IOException("没有可读正文");
   if(!continued&&isHeading(line.toString())){
    add(block.toString(),0,null,null);toc.put(rows.size(),line.toString().trim());add(line.toString(),1,null,null);
   }else add(block.append(line).toString(),0,null,null);
  }
 }
 static String resolve(String base,String href)throws Exception{
  if(href.contains(":")||href.startsWith("//"))return "";
  String fragment="";int hash=href.indexOf('#');if(hash>=0){fragment=java.net.URLDecoder.decode(href.substring(hash+1).replace("+","%2B"),"UTF-8");href=href.substring(0,hash);}
  int query=href.indexOf('?');if(query>=0)href=href.substring(0,query);
  String s=java.net.URLDecoder.decode(href.replace("+","%2B"),"UTF-8");
  if(s.isEmpty())return base+(fragment.isEmpty()?"":"#"+fragment);
  Deque<String> stack=new ArrayDeque<>();
  for(String x:(base.substring(0,base.lastIndexOf('/')+1)+s).split("/")){
   if(x.equals("..")){if(stack.isEmpty())return "";stack.removeLast();}
   else if(!x.isEmpty()&&!x.equals("."))stack.add(x);
  }
  if(stack.isEmpty())return "";return String.join("/",stack)+(fragment.isEmpty()?"":"#"+fragment);
 }
 static String withoutDoctype(String xml)throws IOException{
  int start=xml.indexOf("<!DOCTYPE");if(start<0)return xml;
  int depth=0;char quote=0;int end=-1;
  for(int i=start+9;i<xml.length();i++){
   char c=xml.charAt(i);
   if(quote!=0){if(c==quote)quote=0;continue;}
   if(c=='\''||c=='\"'){quote=c;continue;}
   if(c=='[')depth++;else if(c==']'&&depth>0)depth--;
   else if(c=='>'&&depth==0){end=i+1;break;}
  }
  if(end<0)throw new IOException("EPUB XML 声明不完整");
  return xml.substring(0,start)+xml.substring(end);
 }
 static String replaceHtmlEntities(String xml){
  String[] names={"nbsp","ensp","emsp","thinsp","ndash","mdash","lsquo","rsquo","ldquo","rdquo","hellip","bull","middot","copy","reg","trade","times","divide"};
  int[] values={160,8194,8195,8201,8211,8212,8216,8217,8220,8221,8230,8226,183,169,174,8482,215,247};
  for(int i=0;i<names.length;i++)xml=xml.replace("&"+names[i]+";","&#"+values[i]+";");
  return xml;
 }
 Document xml(String path)throws Exception{
  ZipEntry e=zip.getEntry(path);if(e==null)throw new IOException("EPUB 缺少 "+path);
  ByteArrayOutputStream buf=new ByteArrayOutputStream();
  try(InputStream in=zip.getInputStream(e)){
   byte[] a=new byte[8192];for(int n;(n=in.read(a))>0;){
    expanded+=n;if(buf.size()+n>4*1024*1024||expanded>100000000)throw new IOException("EPUB 章节过大");
    buf.write(a,0,n);
   }
  }
  String s=buf.toString("UTF-8");if(s.startsWith("\uFEFF"))s=s.substring(1);
  if(s.contains("<!ENTITY"))throw new IOException("不支持自定义 XML 实体");
  s=replaceHtmlEntities(withoutDoctype(s));
  DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);f.setExpandEntityReferences(false);
  try{f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);}catch(ParserConfigurationException|UnsupportedOperationException ignored){}
  try{f.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD","");f.setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema","");}catch(IllegalArgumentException|UnsupportedOperationException ignored){}
  DocumentBuilder b=f.newDocumentBuilder();b.setEntityResolver((p,u)->new InputSource(new StringReader("")));
  return b.parse(new InputSource(new StringReader(s)));
 }
 static Element one(Document d,String tag)throws IOException{
  Element e=(Element)d.getElementsByTagNameNS("*",tag).item(0);
  if(e==null)throw new IOException("EPUB 缺少 "+tag);return e;
 }
 void epub()throws Exception{
  if(zip.getEntry("META-INF/encryption.xml")!=null)throw new IOException("暂不支持包含加密资源的 EPUB");
  String opf=one(xml("META-INF/container.xml"),"rootfile").getAttribute("full-path");
  Document d=xml(opf);
  HashMap<String,String> items=new HashMap<>();
  NodeList all=d.getElementsByTagName("*");
  for(int i=0;i<all.getLength();i++){
   Element e=(Element)all.item(i);
   if(e.getAttribute("properties").contains("layout-pre-paginated")||("rendition:layout".equals(e.getAttribute("property"))&&e.getTextContent().trim().equals("pre-paginated")))throw new IOException("暂不支持固定版式 EPUB");
   if("item".equals(e.getLocalName()))items.put(e.getAttribute("id"),resolve(opf,e.getAttribute("href")));
  }
  NodeList spine=d.getElementsByTagNameNS("*","itemref");
  for(int i=0;i<spine.getLength();i++){
   resource=items.get(((Element)spine.item(i)).getAttribute("idref"));
   if(resource==null)throw new IOException("EPUB 阅读顺序无效");
   int start=rows.size();links.put(resource,start);heading=null;
   walk(one(xml(resource),"body"),0,0);flush(0);
   if(rows.size()>start&&heading==null)toc.put(start,"第 "+(i+1)+" 节");
  }
  links.values().removeIf(i->i>=rows.size());
 }
 transient String heading;
 transient StringBuilder para=new StringBuilder();
 transient ArrayList<Mark> spans=new ArrayList<>();
 void flush(int level)throws Exception{
  String s=para.toString();
  if(!s.trim().isEmpty()){
   if(level>0&&heading==null)heading=s.substring(0,Math.min(80,s.length())).trim();
   add(s,level,null,spans);
  }
  para.setLength(0);spans=new ArrayList<>();
 }
 void walk(Node node,int level,int depth)throws Exception{
  if(depth>100)throw new IOException("EPUB 嵌套过深");
  if(node.getNodeType()==Node.TEXT_NODE||node.getNodeType()==Node.CDATA_SECTION_NODE){
   String s=node.getNodeValue().replaceAll("[\\t\\r\\n ]+"," ");
   if(para.length()==0&&s.startsWith(" "))s=s.substring(1);
   para.append(s);return;
  }
  if(!(node instanceof Element))return;
  Element e=(Element)node;String t=e.getLocalName();
  if(t.matches("script|style|iframe|object|audio|video"))return;
  boolean h=t.matches("h[1-6]"),block=h||t.matches("p|div|section|article|li|aside|blockquote|tr|figure|figcaption|pre");
  if(block)flush(level);
  if(h)level=t.charAt(1)-48;
  if(e.hasAttribute("id"))links.put(resource+"#"+e.getAttribute("id"),rows.size());
  if(t.equals("br"))para.append('\n');
  if(t.matches("img|image")){
   flush(level);String src=e.getAttribute("src");if(src.isEmpty())src=e.getAttributeNS("http://www.w3.org/1999/xlink","href");
   String path=resolve(resource,src);if(zip.getEntry(path)!=null)add("\ufffc",0,path,null);return;
  }
  int a=para.length();
  for(Node child=e.getFirstChild();child!=null;child=child.getNextSibling())walk(child,level,depth+1);
  if(para.length()>a){
   if(t.matches("em|i|b|strong"))spans.add(new Mark(a,para.length(),t));
   if(t.equals("a")&&e.hasAttribute("href"))spans.add(new Mark(a,para.length(),"@"+resolve(resource,e.getAttribute("href"))));
  }
  if(block){int headingRow=rows.size();String headingText=h?para.toString().trim():null;flush(level);if(h&&headingText!=null&&!headingText.isEmpty()&&!rows.isEmpty())toc.put(headingRow,headingText.substring(0,Math.min(120,headingText.length())));}
 }
}
