import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

// Local-only Telegram and public GET fixture. No forwarding or tunnel.
class WebhookFixture {
    static final String URL="https://test-123.trycloudflare.com/webhooks/telegram";
    static final AtomicReference<String> calls=new AtomicReference<>("");
    static String mode, current;
    static int tries;

    public static void main(String[] args) throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),8);
        server.createContext("/",x->{
            try (x) {
                String path=x.getRequestURI().getPath();
                int status=200;
                String result="{\"ok\":true,\"result\":true}";
                if (path.startsWith("/case/")) {
                    mode=path.substring(6);
                    current="";
                    tries=0;
                    calls.set("");
                } else if (path.equals("/calls")) {
                    result=calls.get();
                } else if (path.endsWith("/getUpdates")) {
                    String body=new String(x.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                    calls.updateAndGet(s->s+"U");
                    if (mode.equals("stopPoll") && body.contains("\"timeout\":0") && body.contains("\"offset\":43"))
                        result="{\"ok\":true,\"result\":[]}";
                    else if (!body.contains("\"callback_query\"") || !body.contains("\"timeout\":10")) status=422;
                    else if (tries++==0) result="{\"ok\":true,\"result\":[{\"update_id\":41,\"message\":{\"text\":\"/start\"}},{\"update_id\":41,\"message\":{\"text\":\"/start\"}},{\"update_id\":42,\"callback_query\":{\"data\":\"btn\"}}]}";
                    else status=body.contains("\"offset\":43") ? 409 : 422;
                } else if (path.equals("/webhooks/telegram") && (mode.equals("poll") || mode.equals("stopPoll"))) {
                    String body=new String(x.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                    if (!"fixture_secret".equals(x.getRequestHeaders().getFirst("X-Telegram-Bot-Api-Secret-Token"))) status=403;
                    calls.updateAndGet(s->s+(body.contains("/start")?"M":body.contains("btn")?"B":"?"));
                } else if (path.equals("/webhooks/telegram")) {
                    calls.updateAndGet(s->s+"G");
                    status=x.getRequestMethod().equals("GET") && x.getRequestHeaders().keySet().stream()
                            .noneMatch(k->k.toLowerCase().matches(".*(token|authorization|cookie).*")) ? 405 : 403;
                    if (mode.equals("redirect")) {
                        status=302;
                        x.getResponseHeaders().set("Location","/webhooks/telegram");
                    }
                } else if (path.endsWith("/getWebhookInfo")) {
                    calls.updateAndGet(s->s+"I");
                    result="{\"ok\":true,\"result\":{\"url\":\""+current+"\"}}";
                } else if (path.endsWith("/deleteWebhook")) {
                    calls.updateAndGet(s->s+"D");
                    current="";
                } else if (path.endsWith("/setWebhook")) {
                    calls.updateAndGet(s->s+"S");
                    String body=new String(x.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                    boolean valid=x.getRequestMethod().equals("POST") &&
                        x.getRequestHeaders().getFirst("Content-Type").startsWith("application/json") &&
                        body.contains("\"url\":\""+URL+"\"") && body.contains("\"allowed_updates\":[\"message\",\"callback_query\"]") &&
                        body.contains("\"secret_token\":\"fixture_secret\"") && body.contains("\"max_connections\":4");
                    tries++;
                    if (!valid) status=422;
                    else if (mode.equals("permanentDns")) {
                        status=400;
                        result="{\"ok\":false,\"error_code\":400,\"description\":\"Bad Request: failed to resolve host: invalid hostname\"}";
                    }
                    else if (mode.equals("permanent") || mode.equals("invalid")) {
                        status=400;
                        result=mode.equals("invalid")?"<html>fixture_secret</html>":
                            "{\"ok\":false,\"error_code\":400,\"description\":\"Bad Request: invalid port fixture_secret 123:fiction gsk_fake\"}";
                    } else if (mode.equals("exhaust") || tries==1 && (mode.equals("retry") || mode.equals("race"))) {
                        status=400;
                        result="{\"ok\":false,\"error_code\":400,\"description\":\"Bad Request: bad webhook: Failed to resolve host: Temporary failure in name resolution\"}";
                        if (mode.equals("race")) current="https://other.invalid/webhooks/telegram";
                    } else current=URL;
                } else status=404;
                byte[] bytes=result.getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(status,bytes.length);
                x.getResponseBody().write(bytes);
            }
        });
        server.start();
        System.out.println(server.getAddress().getPort());
    }
}
