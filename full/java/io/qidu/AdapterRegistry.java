// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;

/** ID-keyed adapters are independent even when several rule variants share one host. */
final class AdapterRegistry {
    private final Map<String,WebsiteAdapter> adapters=new LinkedHashMap<>();
    AdapterRegistry(Collection<Source> sources)throws Exception{
        if(sources.size()>Library.MAX_SOURCES)throw new Source.Invalid("适配器超过书源数量上限");
        for(Source source:sources)adapters.put(source.id,new LegadoWebsiteAdapter(source));
    }
    WebsiteAdapter get(String id)throws Source.Invalid{
        WebsiteAdapter adapter=adapters.get(id);if(adapter==null)throw new Source.Invalid("书源适配器不存在或已移除");return adapter;
    }
    Collection<WebsiteAdapter> all(){return Collections.unmodifiableCollection(adapters.values());}
}
