package io.qidu;

import java.util.*;

final class ChapterSelection {
    static List<Integer> choose(Library.Catalog catalog,int mode,int first,int last,String current)throws Source.Invalid{
        int count=catalog.ids.size(),begin=0,end=count;
        Integer at=catalog.positions.get(current);
        switch(mode){
            case 0:case 2:break;
            case 1:begin=count-1;break;
            case 3:
                if(first<1||last<first||last>count)throw new Source.Invalid("起止位置应在 1 至 "+count+" 之间，且起点不能超过终点");
                begin=first-1;end=last;break;
            case 4:case 5:
                if(at==null)throw new Source.Invalid("请先打开需要下载的章节");
                begin=at;if(mode==4)end=at+1;break;
            case 6:end=Math.min(count,100);break;
            case 7:end=Math.min(count,500);break;
            case 8:
                if(at!=null)begin=at+1;
                if(begin==count)throw new Source.Invalid("在读章节之后没有更多章节");
                break;
            default:throw new Source.Invalid("未知下载方式");
        }
        List<Integer> result=new ArrayList<>();
        for(int i=begin;i<end;i++)result.add(i);
        return result;
    }
}
