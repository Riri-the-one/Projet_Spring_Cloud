package com.ticketflow.bot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Seul un nonce et un index voyagent dans callback_data, jamais la recherche ni l'identité. */
final class Keyboards {
    record Menu(long chat,long user,long message,long expires,List<Assistant.Action> choices) {}
    private final LinkedHashMap<String,Menu> menus = new LinkedHashMap<>();

    record Keyboard(String nonce,List<List<Map<String,String>>> rows) {}
    Keyboard create(List<Assistant.Action> choices) {
        String nonce = UUID.randomUUID().toString();
        var rows = new ArrayList<List<Map<String,String>>>();
        for (int i=0; i<choices.size(); i++) {
            rows.add(List.of(Map.of("text",choices.get(i).label(),"callback_data",nonce+":"+i)));
        }
        return new Keyboard(nonce,rows);
    }

    synchronized void register(Keyboard keyboard,long chat,long user,long message,long now,List<Assistant.Action> choices) {
        if (choices.isEmpty() || user<=0 || message<=0) return;
        if (menus.size()>=2048) menus.pollFirstEntry();
        menus.put(keyboard.nonce(),new Menu(chat,user,message,now+300,List.copyOf(choices)));
    }

    synchronized Assistant.Action take(String data,long chat,long user,long message,long now) {
        if (!data.matches("[0-9a-f-]{36}:[0-6]")) return null;
        String nonce=data.substring(0,36);
        Menu menu=menus.get(nonce);
        if (menu==null || menu.chat()!=chat || menu.user()!=user || menu.message()!=message) return null;
        int index=data.charAt(37)-'0';
        if (index>=menu.choices().size()) return null;
        menus.remove(nonce);
        return now<menu.expires()?menu.choices().get(index):null;
    }
}
