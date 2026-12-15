package gr.ramsesbazaar.core.service;

import gr.ramsesbazaar.core.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends email through Brevo's transactional email API
 * (https://developers.brevo.com/reference/sendtransacemail). It goes over HTTPS rather than
 * SMTP, which Railway blocks on some plans. Blocking: call it off the request thread.
 */
@Slf4j
@Component
public class BrevoMailer {

    private static final URI ENDPOINT = URI.create("https://api.brevo.com/v3/smtp/email");
    private static final int ATTEMPTS = 2;

    /** {@code replyTo} and {@code toName} may be null. */
    public record Email(String to, String toName, String replyTo, String replyToName, String subject, String text) {
    }

    private final AppProperties.Mail config;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public BrevoMailer(AppProperties props) {
        this.config = props.mail();
    }

    public boolean enabled() {
        return config.enabled();
    }

    /** True once Brevo has accepted the email. Retries once on a server or network error. */
    public boolean send(Email email) {
        if (!enabled()) return false;
        Map<String, Object> to = new LinkedHashMap<>();
        to.put("email", email.to());
        if (email.toName() != null && !email.toName().isBlank()) to.put("name", email.toName());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sender", Map.of("name", "Ramses Bazaar", "email", config.from().trim()));
        body.put("to", List.of(to));
        if (email.replyTo() != null && !email.replyTo().isBlank()) {
            body.put("replyTo", email.replyToName() == null
                    ? Map.of("email", email.replyTo())
                    : Map.of("email", email.replyTo(), "name", email.replyToName()));
        }
        body.put("subject", email.subject());
        body.put("textContent", email.text());
        HttpRequest request = HttpRequest.newBuilder(ENDPOINT)
                .timeout(Duration.ofSeconds(30))
                .header("api-key", config.brevoApiKey().trim())
                .header("content-type", "application/json")
                .header("accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                HttpResponse<String> res = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() / 100 == 2) return true;
                log.warn("Email failed (attempt {}): HTTP {} {}", attempt, res.statusCode(), res.body());
                // A rejected key, sender or address will not fix itself on a retry.
                if (res.statusCode() / 100 == 4) return false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (Exception e) {
                log.warn("Email failed (attempt {}): {}", attempt, e.toString());
            }
            if (attempt < ATTEMPTS) {
                try {
                    Thread.sleep(Duration.ofSeconds(20));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }
}
