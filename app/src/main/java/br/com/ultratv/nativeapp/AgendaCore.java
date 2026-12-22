package br.com.ultratv.nativeapp;

import java.util.*;

/** Programme agenda constructed exclusively from the profile's authorized channels + guide. */
public final class AgendaCore {
    private AgendaCore(){}
    public static final int MAX_EVENTS=200;
    public static final class Event {
        public final LibraryCore.Entry channel;public final GuideCore.Programme programme;private final boolean confirmed;
        Event(LibraryCore.Entry channel,GuideCore.Programme programme,boolean confirmed){this.channel=channel;this.programme=programme;this.confirmed=confirmed;}
        public boolean active(long now){return confirmed&&programme.start<=now&&now<programme.end;}
    }
    public static List<Event> list(List<LibraryCore.Entry> entries,GuideCore.Guide guide,long now,String mode,String query){
        if(guide==null||guide.programmeCount==0)return Collections.emptyList();
        String[] search=LibraryCore.normalize(query).split("\\s+");
        Map<String,LibraryCore.Entry> channels=new LinkedHashMap<>();
        for(LibraryCore.Entry e:entries){
            if(!LibraryCore.live(e)||mode.equals("Esportes")&&!e.category.equals("Esportes"))continue;
            String id=guide.match(e);if(id==null)continue;
            LibraryCore.Entry previous=channels.get(id);if(previous==null||e.favorite&&!previous.favorite)channels.put(id,e);
        }
        Comparator<Event> order=(a,b)->{
            int c=Long.compare(a.programme.start,b.programme.start);if(c!=0)return c;
            c=Long.compare(a.programme.end,b.programme.end);if(c!=0)return c;
            c=a.channel.name.compareToIgnoreCase(b.channel.name);return c!=0?c:a.programme.title.compareToIgnoreCase(b.programme.title);
        };
        PriorityQueue<Event> nearest=new PriorityQueue<>(MAX_EVENTS,(a,b)->order.compare(b,a));
        for(LibraryCore.Entry e:channels.values()){
            GuideCore.Programme current=guide.now(e,now);
            for(GuideCore.Programme p:guide.schedule(e,now,100)){
                if(p.start>now+86400000L||p.end<=now||mode.equals("Agora")&&current!=p)continue;
                String label=LibraryCore.normalize(p.title+" "+e.name+" "+e.group);boolean matches=true;
                for(String word:search)if(!label.contains(word)){matches=false;break;}if(!matches)continue;
                Event item=new Event(e,p,current==p);if(nearest.size()<MAX_EVENTS)nearest.add(item);else if(order.compare(item,nearest.peek())<0){nearest.poll();nearest.add(item);}
            }
        }
        ArrayList<Event> result=new ArrayList<>(nearest);Collections.sort(result,order);return result;
    }
}
