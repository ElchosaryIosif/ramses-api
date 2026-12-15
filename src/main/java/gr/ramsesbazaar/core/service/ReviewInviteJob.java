package gr.ramsesbazaar.core.service;

import gr.ramsesbazaar.core.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Once an hour, emails a review invite to each customer whose order was marked SHIPPED
 * {@link ReviewService#INVITE_AFTER_SHIPPING} ago. One email per order, ever: a failed send is
 * retried on the next run, up to {@link ReviewService#MAX_SEND_ATTEMPTS} times.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReviewInviteJob {

    private final ReviewService reviews;
    private final BrevoMailer mailer;
    private final SettingsService settings;
    private final AppProperties props;

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    public void run() {
        if (!mailer.enabled()) return;
        Instant now = Instant.now();
        for (UUID orderId : reviews.ordersDueForInvite(now)) {
            try {
                reviews.prepareInvite(orderId, now).ifPresent(invite -> {
                    if (mailer.send(email(invite))) reviews.markInviteSent(orderId, Instant.now());
                });
            } catch (RuntimeException e) {
                log.warn("Review invite for order {} failed: {}", orderId, e.toString());
            }
        }
    }

    BrevoMailer.Email email(ReviewService.NewInvite invite) {
        String link = props.siteUrl() + "/review/" + invite.token();
        return new BrevoMailer.Email(invite.email(), null, shopEmail(), "Ramses Bazaar",
                subject(), body(invite.firstName(), invite.productNames(), link));
    }

    static String subject() {
        return "Πώς σας φάνηκε η παραγγελία σας; · How was your order? – Ramses Bazaar";
    }

    static String body(String firstName, java.util.List<String> products, String link) {
        StringBuilder items = new StringBuilder();
        for (String p : products) items.append("• ").append(p).append('\n');
        String name = firstName == null || firstName.isBlank() ? "" : " " + firstName;
        return "Γεια σας" + name + ",\n\n"
                + "Ελπίζουμε να σας αρέσουν όσα παραλάβατε από το Ramses Bazaar:\n" + items + "\n"
                + "Θα μας βοηθούσε πολύ μια σύντομη κριτική. Χρειάζεται ένα λεπτό:\n" + link + "\n\n"
                + "Ο σύνδεσμος είναι προσωπικός και ισχύει για " + ReviewService.LINK_LIFETIME.toDays()
                + " ημέρες. Αν δεν θέλετε να γράψετε κριτική, αγνοήστε αυτό το email· δεν θα σας ξαναγράψουμε γι' αυτό.\n\n"
                + "Ευχαριστούμε,\nRamses Bazaar, Καλαμάτα\n\n"
                + "———\n\n"
                + "Hello" + name + ",\n\n"
                + "We hope you're enjoying your order from Ramses Bazaar:\n" + items + "\n"
                + "A short review would help us a lot. It takes a minute:\n" + link + "\n\n"
                + "The link is personal and works for " + ReviewService.LINK_LIFETIME.toDays()
                + " days. If you'd rather not, just ignore this email; we won't ask again.\n\n"
                + "Thank you,\nRamses Bazaar, Kalamata, Greece\n";
    }

    private String shopEmail() {
        try {
            String e = settings.current().getEmail();
            return e == null || e.isBlank() ? null : e.trim();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
