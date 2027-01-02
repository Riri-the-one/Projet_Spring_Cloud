package com.ticketflow.bot;

import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
class Assistant {
    interface Model { Map<String,Object> decide(String text) throws Exception; default String source() { return "mock"; } }
    interface Reader { String call(String tool, Map<String,Object> args) throws Exception; }
    private final Model model;
    private final Reader reader;
    private static final Pattern CREDENTIAL = Pattern.compile(
            "(?i)\\b(?:bearer\\s+|gsk_|sk-|eyJ[\\w-]+\\.)");
    private static final Pattern REFERENCE = Pattern.compile(
            "(?iuU)(?:#|\\b(?:id|event|événement|evenement|number|numéro|numero|référence|reference)\\s*[:°]?\\s*)([1-9][0-9]*)\\b");
    private static final Pattern PRIVATE = Pattern.compile(
            "(?iu)\\b(régl[eé]|règle|réserv|reserv|adresse|address|phone|téléphone|carte|card|iban|email|mot de passe|login|identifiant|profile|profil|dossier|solde|balance|ach[eè]t|paie|pay|paye|achèt|achet|annul|billet|commande|compte|book|buy|cancel|ticket|order|account|refund|rembours|my\\b|mes\\b|mon\\b|ma\\b|secret|password|token|privé|private)|@|https?:|\\d{7}");
    private static final Pattern DETAIL = Pattern.compile("(?iu).*(?:event|événement|evenement)\\s*#?\\s*([1-9][0-9]*)[ ?.]*");
    private static final Pattern SEARCH = Pattern.compile("(?iu)(?:/search|search(?: for)?|find|show me|cherche|recherche|trouve|je cherche|montre-moi)\\s+(?:(?:un|des|les|a|some) )?(.+?)[?]?");
    static final String SEARCH_TOOL = "search_public_events", DETAIL_TOOL = "get_public_event";

    Assistant(Model model, Reader reader) { this.model=model; this.reader=reader; }

    record Action(String label,Intent intent,int page,Intent back) {}
    record Reply(String text,String source,List<Action> actions) {
        Reply(String text,String source) { this(text,source,List.of()); }
    }
    record Intent(String kind,String value,String focus,String language) {
        static Intent validate(Map<String,Object> fields,boolean en) {
            if (fields.size()==1) {
                String key=fields.keySet().iterator().next();
                Object v=fields.get(key);
                if ("id".equals(key) && (v instanceof Integer || v instanceof Long))
                    return new Intent(key,v.toString(),"overview",en?"en":"fr");
                if (Set.of("keyword","venue").contains(key) && v instanceof String s)
                    return new Intent(key,s,"overview",en?"en":"fr");
            }
            if (!fields.keySet().equals(Set.of("kind","value","focus","language"))) throw new IllegalArgumentException();
            return new Intent((String)fields.get("kind"),(String)fields.get("value"),
                    (String)fields.get("focus"),(String)fields.get("language"));
        }

        Intent {
            if (!Set.of("fr","en").contains(language) || !Set.of("overview","price","place","date").contains(focus)
                    || value.length()>80 || value.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
            boolean valid=switch (kind) {
                case "list","refuse","clarify" -> value.isEmpty();
                case "venue","keyword" -> !value.isBlank();
                case "id" -> value.matches("[1-9][0-9]*") && Long.parseLong(value)>0;
                default -> false;
            };
            if (!valid) throw new IllegalArgumentException();
        }
    }

    static boolean english(String text) {
        return !text.startsWith("/") && text.matches("(?iu).*\\b(find|search|show|what|list|events?|book|my|pay|cancel|buy|please|give|where|when|which|help|tell|how|available|price|cost)\\b.*");
    }

    static Map<String,Object> mock(String text) {
        var event = DETAIL.matcher(text);
        if (event.matches()) return Map.of("id", Long.parseLong(event.group(1)));
        var search = SEARCH.matcher(text);
        if (search.matches()) return Map.of("keyword", search.group(1));
        String lang=english(text)?"en":"fr";
        String clean=text.replaceFirst("[?.! ]+$","");
        if (clean.matches("(?iu)(events|list events|événements|liste des événements|quels événements sont disponibles)"))
            return Map.of("kind","list","value","","focus","overview","language",lang);
        if (clean.matches("(?iu)(quels concerts sont disponibles|what concerts are available|which concerts are available)"))
            return Map.of("keyword","concert");
        var venue=Pattern.compile("(?iu)(?:quels événements ont lieu à|what events are (?:in|at)|events in) (.+)").matcher(clean);
        if (venue.matches()) return Map.of("venue",venue.group(1));
        var prompts=Map.of("price","combien coûte|quel est le prix de|how much is|how much does",
                "place","où se déroule|où a lieu|where is","date","quand aura lieu|quand a lieu|when is",
                "overview","tell me about|parle-moi de");
        for (var entry:prompts.entrySet()) {
            var match=Pattern.compile("(?iu)(?:"+entry.getValue()+") (?:(?:le|la|the) )?(.+?)(?: cost)?").matcher(clean);
            if (match.matches()) return Map.of("kind","keyword","value",match.group(1),"focus",entry.getKey(),"language",lang);
        }
        return Map.of("kind","clarify","value","","focus","overview","language",lang);
    }

    String answer(String input) { return reply(input).text(); }

    private static String help(boolean en) {
        return en ? "Welcome to TicketFlow! Try “What events are in Rabat?”\n/search concert · /event 12"
                : "Bienvenue sur TicketFlow ! Essayez « Quels événements ont lieu à Rabat ? »\n/search concert · /event 12";
    }

    private static String refuse(boolean en) {
        return en ? "Public catalogue only. No private data or transactions."
                : "Catalogue public uniquement. Ni données privées ni transactions.";
    }

    Reply reply(String input) { return reply(input,false); }

    private static Action list(boolean en) {
        return new Action(en?"Browse events":"Voir les événements",
                new Intent("list","","overview",en?"en":"fr"),0,null);
    }

    private static Reply menu(boolean en,String source) {
        return new Reply(help(en),source,List.of(list(en),
                new Action(en?"Find concerts":"Chercher des concerts",
                        new Intent("keyword","concert","overview",en?"en":"fr"),0,null),
                new Action(en?"Français":"English",new Intent("clarify","","overview",en?"fr":"en"),0,null)));
    }

    Reply reply(String input,boolean englishUser) {
        String text=input.strip();
        boolean en=english(text) || text.startsWith("/") && englishUser;
        if (text.isBlank() || text.length()>400 || text.equals("/start") || text.equals("/help"))
            return menu(en,"mock");
        if (PRIVATE.matcher(text).find() || CREDENTIAL.matcher(text).find()) return new Reply(refuse(en),"mock");
        boolean command=text.startsWith("/");
        if (command && !text.matches("/(search .+|event [1-9][0-9]*)")) return menu(en,"mock");

        Intent intent;
        String source=command?"mock":model.source();
        try {
            intent=Intent.validate(command?mock(text):model.decide(text),en);
        } catch (Exception ex) {
            source=ex instanceof Groq.Failure failure ? "fallback-"+failure.status
                    : ex instanceof java.net.http.HttpTimeoutException ? "fallback-timeout" : "fallback";
            try { intent=Intent.validate(mock(text),en); }
            catch (RuntimeException invalid) { return new Reply(help(en),source); }
        }
        // A model-generated number is not evidence of the user's intended event.
        if (intent.kind().equals("id")) {
            var reference=REFERENCE.matcher(text);
            if (!reference.find() || !reference.group(1).equals(intent.value()) || reference.find())
                return menu(en,"mock");
        }
        return read(intent,0,null,source,command,text.matches("(?iu).*(disponib|available|availability).*"));
    }

    Reply click(Action action) {
        return read(action.intent(),action.page(),action.back(),"mock",false,false);
    }

    private Reply read(Intent intent,int page,Intent back,String source,boolean command,boolean availability) {
        boolean en=intent.language().equals("en");
        if (intent.kind().equals("refuse")) return new Reply(refuse(en),source);
        if (intent.kind().equals("clarify")) return menu(en,source);
        boolean detail=intent.kind().equals("id");
        Map<String,Object> args=switch (intent.kind()) {
            case "list" -> Map.of();
            case "id" -> Map.of("id",Long.parseLong(intent.value()));
            default -> Map.of(intent.kind(),intent.value());
        };
        if (!detail && page>0) {
            args=new HashMap<>(args);
            args.put("page",page);
            args.put("size",5);
        }
        try {
            var rows=JsonMapper.shared().readTree(reader.call(detail?DETAIL_TOOL:SEARCH_TOOL,args));
            if (!rows.isArray() || rows.size()>(detail?1:5)) throw new IllegalStateException();
            var actions=new ArrayList<Action>();
            if (back!=null) actions.add(new Action(en?"Back":"Retour",back,page,null));
            if (!detail && page>0) actions.add(new Action(en?"Previous":"Précédent",intent,page-1,null));
            if (rows.isEmpty()) return new Reply(detail
                    ? (en ? "Event not found." : "Événement introuvable.")
                    : (en ? "No results by title or exact venue." : "Aucun résultat par titre ou lieu exact."),source,
                    actions.isEmpty()?List.of(list(en)):actions);
            var lines=new StringJoiner("\n\n");
            for (var row:rows) {
                var id=row.path("id");
                if (!id.isIntegralNumber() || !id.canConvertToLong() || id.asLong()<1
                        || detail && id.asLong()!=Long.parseLong(intent.value())) throw new IllegalStateException();
                lines.add(render(row,intent.focus(),en,command));
                if (!detail) actions.add(new Action((en?"Details #":"Détails #")+id,
                        new Intent("id",id.toString(),"overview",intent.language()),page,intent));
            }
            if (!detail && rows.size()==5 && page<19) actions.add(new Action(en?"Next":"Suivant",intent,page+1,null));
            if (actions.isEmpty()) actions.add(list(en));
            if (availability)
                lines.add(en?"The catalogue does not show remaining seats.":"Le catalogue ne précise pas les places restantes.");
            return new Reply(lines.toString(),source,List.copyOf(actions));
        } catch (Exception ex) {
            return new Reply(en?"Catalogue unavailable.":"Catalogue indisponible.",source);
        }
    }

    private static String render(tools.jackson.databind.JsonNode row,String focus,boolean en,boolean command) {
        String title=row.get("title").asString(), venue=row.get("venue").asString();
        String raw=row.get("startsAt").asString(), price=row.get("price").toString();
        var format=java.time.format.DateTimeFormatter.ofPattern(en?"d MMMM uuuu 'at' HH:mm":"d MMMM uuuu 'à' HH:mm",
                en?Locale.ENGLISH:Locale.FRENCH).withZone(java.time.ZoneOffset.UTC);
        String date=command?raw+" (UTC)":format.format(java.time.Instant.parse(raw))+" UTC";
        String line=switch (focus) {
            case "price" -> (en?"The listed price for %s is %s.":"Le prix indiqué pour %s est de %s.").formatted(title,price);
            case "place" -> (en?"%s takes place at %s.":"%s se déroule à %s.").formatted(title,venue);
            case "date" -> (en?"%s takes place on %s.":"%s aura lieu le %s.").formatted(title,date);
            default -> command ? (en?"#%s · %s · %s · %s · Price: %s":"#%s · %s · %s · %s · Prix : %s").formatted(row.get("id"),title,venue,date,price)
                    : (en?"%s takes place at %s on %s. Price: %s (#%s).":"%s se déroule à %s le %s. Prix : %s (#%s).")
                    .formatted(title,venue,date,price,row.get("id"));
        };
        return line.replaceAll("[\\p{Cc}\\p{Cf}]"," ");
    }
}
