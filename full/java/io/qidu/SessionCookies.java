// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import okhttp3.*;

/** Bounded process-only cookies; never persisted, shared across hosts, or logged. */
final class SessionCookies implements CookieJar {
    private final LinkedHashMap<String,List<Cookie>> hosts=new LinkedHashMap<>(16,.75f,true);
    @Override public synchronized void saveFromResponse(HttpUrl url,List<Cookie> incoming){
        List<Cookie> cookies=new ArrayList<>(hosts.getOrDefault(url.host(),Collections.emptyList()));
        long now=System.currentTimeMillis();cookies.removeIf(c->c.expiresAt()<=now);
        for(Cookie cookie:incoming){
            if(!cookie.domain().equals(url.host()))continue;
            cookies.removeIf(c->c.name().equals(cookie.name())&&c.path().equals(cookie.path()));
            if(cookie.expiresAt()>now&&cookie.toString().length()<=4096)cookies.add(cookie);
        }
        while(cookies.size()>32)cookies.remove(0);
        hosts.put(url.host(),cookies);while(hosts.size()>64)hosts.remove(hosts.keySet().iterator().next());
    }
    synchronized void clearHost(String host){hosts.remove(host);}
    @Override public synchronized List<Cookie> loadForRequest(HttpUrl url){
        List<Cookie> stored=hosts.get(url.host());if(stored==null)return Collections.emptyList();
        long now=System.currentTimeMillis();stored.removeIf(c->c.expiresAt()<=now);
        List<Cookie> result=new ArrayList<>();for(Cookie cookie:stored)if(cookie.matches(url))result.add(cookie);
        return result;
    }
}
