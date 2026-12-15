import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

// Synthetic alerts only, on the smoke test's private network.
class Receiver {
    public static void main(String[] args) throws Exception {
        var server = HttpServer.create(new InetSocketAddress(8099), 0);
        server.createContext("/test", exchange -> {
            try (exchange) {
                if (!"POST".equals(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }
                var body = exchange.getRequestBody().readNBytes(65537);
                if (body.length > 65536) {
                    exchange.sendResponseHeaders(413, -1);
                    return;
                }
                System.out.println(new String(body, StandardCharsets.UTF_8).strip());
                exchange.sendResponseHeaders(200, -1);
            }
        });
        server.start();
    }
}
