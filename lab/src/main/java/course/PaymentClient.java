package course;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
public final class PaymentClient {
    private final URI endpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper json = new ObjectMapper();
    public PaymentClient(URI endpoint) {
        if (!endpoint.getHost().equals("127.0.0.1") && !endpoint.getHost().equals("localhost"))
            throw new IllegalArgumentException("lab payment must be local");
        this.endpoint = endpoint;
    }
    public String capture(Shop.Order order) throws Exception {
        var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(2))
            .header("Content-Type", "application/json").header("Idempotency-Key", order.id())
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("orderId",order.id(),"amount",order.total())))).build();
        var response = http.send(request,HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IllegalStateException("payment unavailable");
        var node = json.readTree(response.body());
        if (!node.path("status").asText().equals("CAPTURED") || node.path("paymentId").asText().isBlank())
            throw new IllegalStateException("payment rejected");
        return node.path("paymentId").asText();
    }
}
