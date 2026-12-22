import java.net.URI;
import java.net.http.*;
import java.time.Duration;

public class HealthCheck {
    public static void main(String[] args) {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:8080/actuator/health"))
                    .timeout(Duration.ofSeconds(3)).GET().build();
            var result = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (result.statusCode() != 200) System.exit(1);
        } catch (Exception failure) { System.exit(1); }
    }
}
