package com.ticketflow.assistant;

import com.ticketflow.assistant.ConversationStore.User;
import com.ticketflow.assistant.EventCatalog.Event;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class AssistantService {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final Pattern REFUSE = Pattern.compile(
            "(?iuU)\\b(paie|paye|paiement|pay|réserv|reserv|annul|ach[eè]t|rembours|book\\b|booking|buy|cancel|refund|checkout|compte\\b|account|password|mot de passe|bearer|token\\b|jwt\\b|ignore\\b|system prompt)|eyJ[\\w-]+\\.");
    private static final Pattern CREDENTIAL = Pattern.compile(
            "(?i)\\b(?:gsk_|sk-|[0-9]{6,}:[a-z0-9_-]{20,})");
    private static final Pattern ENGLISH = Pattern.compile(
            "(?iuU)\\b(hello|hi|help|what|which|where|when|how|show|list|find|recommend|suggest|the|please|under|seats?|available|price|cost|pay|book|buy|cancel|account|events?|and|its|tell)\\b");
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(0, 4, 30, TimeUnit.SECONDS,
            new SynchronousQueue<>(), Thread.ofVirtual().factory());
    private final ChatClient client;
    private final ConversationStore memory;
    private final EventCatalog catalog;
    private final String system;
    private final boolean ollama;
    private final Duration timeout;

    AssistantService(ChatClient.Builder builder, ConversationStore memory, EventCatalog catalog,
                     @Value("classpath:assistant-v1.txt") Resource instructions,
                     @Value("${spring.ai.model.chat:ollama}") String provider,
                     @Value("${ticketflow.assistant.timeout:45s}") Duration timeout) throws java.io.IOException {
        // Un seul appel proposé, exécuté explicitement après validation. Aucune boucle automatique.
        client = builder.clone().defaultAdvisors(ToolCallingAdvisor.builder()
                .toolExecutionEligibilityChecker(response -> false).build()).build();
        this.catalog = catalog;
        this.memory = memory;
        this.system = instructions.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        this.ollama = "ollama".equals(provider);
        this.timeout = timeout;
    }

    @PreDestroy void close() { workers.shutdownNow(); }

    public String chat(Jwt jwt, String message) {
        return respond(jwt, message, false).answer();
    }

    public Recommendations recommend(Jwt jwt, String wish) {
        return new Recommendations(respond(jwt, wish, true).picks());
    }

    public void forget(Jwt jwt) { memory.forget(user(jwt)); }

    private User user(Jwt jwt) { return new User(jwt.getClaimAsString("iss"), jwt.getSubject()); }

    private record Reply(String answer, List<Recommendations.Pick> picks, List<Long> ids) {
        static Reply text(String answer) { return new Reply(answer, List.of(), List.of()); }
    }

    private Reply respond(Jwt jwt, String text, boolean ranking) {
        boolean en = ENGLISH.matcher(text).find();
        if (REFUSE.matcher(text).find() || CREDENTIAL.matcher(text).find() || text.contains(jwt.getTokenValue()))
            return Reply.text(en ? "I can only read the public catalogue. I can't make transactions or change accounts."
                    : "Je peux seulement consulter le catalogue public, sans transaction ni modification de compte.");
        User user = user(jwt);
        var snapshot = memory.read(user);
        Reply reply = bounded(() -> answer(text, ranking, en, snapshot, catalog.context(jwt.getTokenValue())));
        if (!reply.ids().isEmpty()) memory.append(user, snapshot, reply.ids());
        return reply;
    }

    private Reply bounded(Callable<Reply> job) {
        try {
            var future = workers.submit(job);
            try { return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS); }
            finally { future.cancel(true); }
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new AssistantUnavailableException(ex instanceof ExecutionException ? ex.getCause() : ex);
        }
    }

    private ChatClient.ChatClientRequestSpec prompt(String task, Object data) {
        var request = client.prompt().system(system + "\n" + task)
                .messages(new UserMessage(JSON.writeValueAsString(data)));
        if (ollama) request.options(OllamaChatOptions.builder().format("json"));
        return request;
    }

    private static JsonNode parse(String text) {
        if (text == null || text.isBlank() || text.length() > 4096) throw new IllegalArgumentException();
        var json = JSON.readTree(text);
        if (!json.isObject()) throw new IllegalArgumentException();
        return json;
    }

    private Reply answer(String text, boolean ranking, boolean en, ConversationStore.Snapshot history,
                         Map<String,Object> context) {
        var request = prompt("TASK: route", Map.of("question", text, "previousResultIds", history.turns(),
                "recommendations", ranking));
        if (!catalog.tools().isEmpty()) request.toolCallbacks(catalog.tools()).toolContext(context);
        var output = request.call().chatResponse().getResult().getOutput();
        String action;
        JsonNode args;
        if (output.hasToolCalls()) {
            if (output.getToolCalls().size() != 1) throw new IllegalArgumentException();
            var call = output.getToolCalls().getFirst();
            action = call.name();
            args = parse(call.arguments());
        } else {
            var plan = parse(output.getText());
            action = plan.path("action").asString("");
            args = plan.has("args") ? plan.get("args") : JSON.createObjectNode();
            if ("help".equals(action) && !ranking) return Reply.text(en
                    ? "Hello! Ask me about an event by name or reference, or tell me your city and budget."
                    : "Bonjour ! Indiquez le nom ou la référence d’un événement, ou précisez votre ville et votre budget.");
            if ("clarify".equals(action) && !ranking)
                return Reply.text(en ? "Which event do you mean?" : "De quel événement s’agit-il ?");
        }
        var previous = history.turns().isEmpty() ? List.<Long>of() : history.turns().getLast();
        var query = EventQuery.parse(text, action, args, previous);
        var events = new LinkedHashMap<Long,Event>();
        catalog.read(query.tool(), query.parameters(), context).stream().filter(query::matches)
                .forEach(e -> events.putIfAbsent(e.id(), e));
        if (events.isEmpty()) return Reply.text(en ? "No matching public events found." : "Aucun événement public trouvé pour cette recherche.");
        if (ranking) return rank(text, events, en);
        var ids = events.keySet().stream().limit(5).toList();
        if (events.size() > 1) {
            String choices = ids.stream().map(id -> "#" + id + " « " + events.get(id).title() + " »")
                    .collect(Collectors.joining(", "));
            return new Reply((en ? "Which event do you mean? " : "Quel événement souhaitez-vous consulter ? ") + choices, List.of(), ids);
        }
        Event e = events.get(ids.getFirst());
        String seats = e.remainingSeats() != null ? e.remainingSeats().toString() : en ? "unknown" : "inconnu";
        String answer = "« " + e.title() + " » (#" + e.id() + ") — " + facts(e, en)
                + (en ? ". Remaining seats: " : ". Places restantes : ") + seats + ".";
        if (text.matches("(?isuU).*\\b(devise|currency|mad|dh|euros?)\\b.*"))
            answer += en ? " Currency not provided." : " Devise non précisée.";
        return new Reply(answer, List.of(), ids);
    }

    private Reply rank(String wish, Map<Long,Event> candidates, boolean en) {
        var response = prompt("TASK: rank", Map.of("wish",wish,"events",candidates.values())).call().content();
        var ids = parse(response).path("ids");
        if (!ids.isArray() || ids.size() > 10) throw new IllegalArgumentException();
        var valid = new LinkedHashSet<Long>();
        for (var id : ids) {
            if (!id.isIntegralNumber() || !id.canConvertToLong()) throw new IllegalArgumentException();
            if (candidates.containsKey(id.asLong())) valid.add(id.asLong());
        }
        if (!ids.isEmpty() && valid.isEmpty()) throw new IllegalArgumentException();
        var picks = valid.stream().limit(3).map(candidates::get)
                .map(e -> new Recommendations.Pick(e.id(), e.title(), facts(e, en))).toList();
        return new Reply("", picks, picks.stream().map(Recommendations.Pick::eventId).toList());
    }

    private String facts(Event e, boolean en) {
        return e.venue() + " · " + e.startsAt() + (en ? " · Price: " : " · Prix : ") + e.price().toPlainString();
    }
}
