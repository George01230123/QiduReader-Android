// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import okhttp3.HttpUrl;

// Reserved .invalid domain. Exercise the real HTML parser without network access.
final class Demo {
    static final String json="{\"bookSourceName\":\"栖读示例 · 离线\",\"bookSourceUrl\":\"https://sample.qidu.invalid/\",\"searchUrl\":\"/search?q={{key}}\",\"ruleSearch\":{\"bookList\":\"@css:.book\",\"name\":\"a@text\",\"author\":\".author@text\",\"bookUrl\":\"a@href\"},\"ruleToc\":{\"chapterList\":\"@css:.chapter\",\"chapterName\":\"text\",\"chapterUrl\":\"href\"},\"ruleContent\":{\"content\":\"@css:article p@text\"}}";
    static final String[] titles={"第一章 末班车","第二章 灯塔","第三章 潮汐"};
    static final String[] scenes={
        "小满到站的时候，站台上只剩一盏灯。她把那张没有日期的车票递进窗口。老人看了一眼，取下墙上的铜钥匙。|“往海边去的车，得等雨停。”|雨停得很快。车门打开，整节车厢里只有一只睡熟的猫。小满刚刚坐稳，那只猫就把爪子搭在了她的行李箱上。",
        "车窗外的灯塔每隔九秒亮一次。到了第七次，窗玻璃上映出一个她很熟悉的侧影。|她回过头。座位上没有人，只有一本翻开的航海日记。|日记的第一页画了一条蓝线，从车站出发，穿过整片海湾，终点是她小时候住过的那栋白房子。",
        "退潮时，通往白房子的石阶露出水面。小满用铜钥匙打开门，屋子里有刚烤好的面包香。|桌上压着一张纸条，字迹和她自己的很像。|“给晚到的我，窗台上那盆薄荷记得浇水。”"
    };
    static String html(HttpUrl u)throws Source.Invalid{
        String path=u.encodedPath();
        if(path.equals("/search")){
            String key=u.queryParameter("q");
            if(key==null||!"雨停以后 栖读".contains(key))return "";
            return "<section class=book><a href='/book'>雨停以后</a><span class=author>栖读</span></section>";
        }
        StringBuilder b=new StringBuilder();
        for(int i=0;i<titles.length;i++){
            if(path.equals("/"+i))return "<article><p>"+scenes[i].replace("|","</p><p>")+"</p></article>";
            b.append("<a class=chapter href='/").append(i).append("'>").append(titles[i]).append("</a>");
        }
        if(path.equals("/book"))return b.toString();
        throw new Source.Invalid("没有对应的示例页面");
    }
}
