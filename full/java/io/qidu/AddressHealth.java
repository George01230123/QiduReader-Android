// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Brief route preference only; every address must still come from this request's vetted DNS. */
final class AddressHealth {
    private static final Map<String,Entry> preferred=new LinkedHashMap<>();
    private static final class Entry {final InetAddress ip;final long at;Entry(InetAddress ip){this.ip=ip;at=System.nanoTime();}}
    static synchronized void clear(){preferred.clear();}
    static synchronized void success(String host,InetAddress ip){
        preferred.put(host,new Entry(ip));while(preferred.size()>128)preferred.remove(preferred.keySet().iterator().next());
    }
    static synchronized List<InetAddress> order(String host,List<InetAddress> vetted){
        List<InetAddress> v4=new ArrayList<>(),v6=new ArrayList<>(),out=new ArrayList<>();
        for(InetAddress ip:vetted)(ip.getAddress().length==4?v4:v6).add(ip);
        boolean six=!vetted.isEmpty()&&vetted.get(0).getAddress().length==16;
        for(int i=0;i<Math.max(v4.size(),v6.size());i++){
            List<InetAddress> first=six?v6:v4,second=six?v4:v6;
            if(i<first.size())out.add(first.get(i));if(i<second.size())out.add(second.get(i));
        }
        Entry entry=preferred.get(host);
        if(entry!=null){
            if(System.nanoTime()-entry.at>TimeUnit.MINUTES.toNanos(2))preferred.remove(host);
            else if(out.remove(entry.ip))out.add(0,entry.ip);
        }
        return out;
    }
}
