import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;

/** Single fixed destination; never forward caller-controlled URLs, headers or response bodies. */
public class TelegramRelay {
    static final String PATH = "/webhooks/telegram";
    static final String HEADER = "X-Telegram-Bot-Api-Secret-Token";
    static final int LIMIT = 32768;
    final URI gateway;
    final String secret;
    final HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(2)).build();

    TelegramRelay(int port, String secret) {
        if (secret == null || secret.isBlank()) throw new IllegalArgumentException("Missing webhook secret");
        this.secret = secret;
        gateway = URI.create("http://127.0.0.1:" + port + PATH);
    }

    int forward(HttpExchange exchange) throws IOException, InterruptedException {
        if (!PATH.equals(exchange.getRequestURI().toString())) return 404;
        if (!"POST".equals(exchange.getRequestMethod())) return 405;
        var headers = exchange.getRequestHeaders();
        if (!List.of(secret).equals(headers.get(HEADER))) return 403;
        String type = headers.getFirst("Content-Type");
        if (type == null || !type.split(";",2)[0].trim().equalsIgnoreCase("application/json")) return 415;
        byte[] body = exchange.getRequestBody().readNBytes(LIMIT+1);
        if (body.length > LIMIT) return 413;
        var request = HttpRequest.newBuilder(gateway).timeout(Duration.ofSeconds(6))
                .header(HEADER,headers.getFirst(HEADER)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        int status = client.send(request,HttpResponse.BodyHandlers.discarding()).statusCode();
        return status >= 300 && status < 400 ? 502 : status;
    }

    void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            int status;
            try { status = forward(exchange); }
            catch (Exception unavailable) { status = 502; }
            exchange.sendResponseHeaders(status,-1);
        }
    }

    public static void main(String[] args) throws IOException {
        var relay = new TelegramRelay(Integer.parseInt(args[0]),System.getenv("TELEGRAM_WEBHOOK_SECRET"));
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),32);
        server.createContext("/",relay::handle);
        server.setExecutor(new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.AbortPolicy()));
        server.start();
        System.out.println(server.getAddress().getPort());
    }
}
