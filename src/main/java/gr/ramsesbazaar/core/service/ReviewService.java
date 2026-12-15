package gr.ramsesbazaar.core.service;

import gr.ramsesbazaar.core.config.ApiException;
import gr.ramsesbazaar.core.dto.ReviewDtos;
import gr.ramsesbazaar.core.entity.OrderItem;
import gr.ramsesbazaar.core.entity.OrderStatus;
import gr.ramsesbazaar.core.entity.Product;
import gr.ramsesbazaar.core.entity.Review;
import gr.ramsesbazaar.core.entity.ReviewInvite;
import gr.ramsesbazaar.core.entity.ReviewStatus;
import gr.ramsesbazaar.core.entity.ShopOrder;
import gr.ramsesbazaar.core.repository.ProductRepository;
import gr.ramsesbazaar.core.repository.ReviewInviteRepository;
import gr.ramsesbazaar.core.repository.RatingSummary;
import gr.ramsesbazaar.core.repository.ReviewRepository;
import gr.ramsesbazaar.core.repository.ShopOrderRepository;
import gr.ramsesbazaar.core.seo.Slugs;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reviews from verified buyers only. There is no public way to post one: a customer gets a
 * private link by email after their order ships (see {@link ReviewInviteJob}), and it lets them
 * review each product in that order once. Every review waits for the shop to publish it.
 */
@Service
@RequiredArgsConstructor
public class ReviewService {

    /** How long after shipping the invite goes out: time to arrive and be tried. */
    public static final Duration INVITE_AFTER_SHIPPING = Duration.ofDays(7);
    /** Orders shipped longer ago than this never get an invite (e.g. marked SHIPPED very late). */
    public static final Duration INVITE_WINDOW = Duration.ofDays(45);
    public static final Duration LINK_LIFETIME = Duration.ofDays(60);
    public static final int MAX_SEND_ATTEMPTS = 3;

    private static final int MAX_BODY = 2000;
    private static final int MAX_AUTHOR = 40;
    private static final int PUBLIC_LIMIT = 50;
    private static final int ADMIN_LIMIT = 300;
    /** Links are how spam gets in; nobody needs one to describe a necklace. */
    private static final Pattern LINK = Pattern.compile("(?i)(https?://|www\\.|\\b[a-z0-9-]+\\.(com|net|org|ru|xyz|top|io|info|biz)\\b)");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ReviewRepository reviews;
    private final ReviewInviteRepository invites;
    private final ShopOrderRepository orders;
    private final ProductRepository products;

    /** A new invite token for an order, ready to email. Replaces any earlier, unsent one. */
    public record NewInvite(String token, String email, String firstName, List<String> productNames) {
    }

    // ---------------------------------------------------------------- invites

    @Transactional(readOnly = true)
    public List<UUID> ordersDueForInvite(Instant now) {
        return orders.dueForReviewInvite(now.minus(INVITE_AFTER_SHIPPING), now.minus(INVITE_WINDOW), MAX_SEND_ATTEMPTS);
    }

    /** Stores a fresh token's hash for the order and returns the token; empty if the order can't be reviewed. */
    @Transactional
    public Optional<NewInvite> prepareInvite(UUID orderId, Instant now) {
        ShopOrder order = orders.findById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.SHIPPED || order.getItems().isEmpty()) {
            return Optional.empty();
        }
        ReviewInvite invite = invites.findById(orderId).orElseGet(() -> {
            ReviewInvite i = new ReviewInvite();
            i.setOrderId(orderId);
            return i;
        });
        if (invite.getSentAt() != null) return Optional.empty();
        String token = newToken();
        invite.setTokenHash(hash(token));
        invite.setAttempts(invite.getAttempts() + 1);
        invite.setExpiresAt(now.plus(LINK_LIFETIME));
        invites.save(invite);
        List<String> names = order.getItems().stream().map(OrderItem::getProductName).distinct().toList();
        return Optional.of(new NewInvite(token, order.getCustomerEmail(), firstName(order.getCustomerName()), names));
    }

    @Transactional
    public void markInviteSent(UUID orderId, Instant now) {
        invites.findById(orderId).ifPresent(i -> i.setSentAt(now));
    }

    // ---------------------------------------------------------------- customer side

    @Transactional(readOnly = true)
    public ReviewDtos.Invite invite(String token) {
        ShopOrder order = orderFor(token);
        Set<String> reviewed = reviews.findByOrderId(order.getId()).stream()
                .map(Review::getProductId).collect(Collectors.toSet());
        Map<String, Product> catalogue = products.findAllById(productIds(order)).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<String, ReviewDtos.InviteItem> items = new LinkedHashMap<>();
        for (OrderItem i : order.getItems()) {
            Product p = catalogue.get(i.getProductId());
            items.putIfAbsent(i.getProductId(), new ReviewDtos.InviteItem(
                    i.getProductId(),
                    p != null ? p.getName() : i.getProductName(),
                    p != null ? p.getImage() : null,
                    p != null ? Slugs.of(p) : null,
                    reviewed.contains(i.getProductId())));
        }
        ReviewInvite invite = invites.findById(order.getId()).orElseThrow();
        return new ReviewDtos.Invite(firstName(order.getCustomerName()), displayName(order.getCustomerName()),
                invite.getExpiresAt(), List.copyOf(items.values()));
    }

    @Transactional
    public void submit(String token, ReviewDtos.Submit req) {
        if (req == null || req.productId() == null) throw bad("invalid_review");
        ShopOrder order = orderFor(token);
        OrderItem item = order.getItems().stream()
                .filter(i -> i.getProductId().equals(req.productId())).findFirst()
                .orElseThrow(() -> bad("not_in_order"));
        if (req.rating() == null || req.rating() < 1 || req.rating() > 5) throw bad("invalid_rating");
        String body = clean(req.body(), MAX_BODY);
        if (LINK.matcher(body).find()) throw bad("links_not_allowed");
        String author = clean(req.author(), MAX_AUTHOR).replaceAll("\\s+", " ");
        if (author.isEmpty()) author = displayName(order.getCustomerName());
        if (LINK.matcher(author).find()) throw bad("links_not_allowed");
        if (reviews.findByOrderId(order.getId()).stream().anyMatch(r -> r.getProductId().equals(item.getProductId()))) {
            throw new ApiException(HttpStatus.CONFLICT, "already_reviewed");
        }

        Review r = new Review();
        r.setOrderId(order.getId());
        r.setProductId(item.getProductId());
        r.setProductName(item.getProductName());
        r.setAuthor(author);
        r.setRating(req.rating());
        r.setBody(body);
        try {
            reviews.saveAndFlush(r);
        } catch (DataIntegrityViolationException e) {
            // Two submissions at once: the unique (order, product) key let only one in.
            throw new ApiException(HttpStatus.CONFLICT, "already_reviewed");
        }
    }

    @Transactional(readOnly = true)
    public ReviewDtos.ProductReviews published(String productId) {
        RatingSummary s = reviews.summary(productId);
        List<ReviewDtos.PublicReview> list = reviews
                .findByProductIdAndStatusOrderByCreatedAtDesc(productId, ReviewStatus.PUBLISHED, PageRequest.of(0, PUBLIC_LIMIT))
                .stream().map(ReviewDtos.PublicReview::from).toList();
        return new ReviewDtos.ProductReviews(s == null || !s.any() ? 0 : s.count(), s == null || !s.any() ? null : s.average(), list);
    }

    // ---------------------------------------------------------------- admin

    @Transactional(readOnly = true)
    public List<ReviewDtos.AdminReview> all() {
        List<Review> list = reviews.findAllByOrderByCreatedAtDesc(PageRequest.of(0, ADMIN_LIMIT));
        Map<UUID, String> customers = orders.findAllById(list.stream().map(Review::getOrderId).distinct().toList())
                .stream().collect(Collectors.toMap(ShopOrder::getId, ShopOrder::getCustomerName));
        return list.stream().map(r -> admin(r, customers.getOrDefault(r.getOrderId(), ""))).toList();
    }

    @Transactional
    public ReviewDtos.AdminReview moderate(UUID id, ReviewDtos.Moderate req) {
        if (req == null) throw bad("invalid_review");
        Review r = reviews.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "not_found"));
        if (req.status() != null) {
            ReviewStatus status;
            try {
                status = ReviewStatus.valueOf(req.status());
            } catch (IllegalArgumentException e) {
                throw bad("invalid_status");
            }
            if (status == ReviewStatus.PUBLISHED && r.getPublishedAt() == null) r.setPublishedAt(Instant.now());
            r.setStatus(status);
        }
        if (req.reply() != null) r.setReply(clean(req.reply(), MAX_BODY));
        String customer = orders.findById(r.getOrderId()).map(ShopOrder::getCustomerName).orElse("");
        return admin(r, customer);
    }

    // ---------------------------------------------------------------- helpers

    private ShopOrder orderFor(String token) {
        if (token == null || !TOKEN.matcher(token).matches()) throw notFound();
        ReviewInvite invite = invites.findByTokenHash(hash(token)).orElseThrow(ReviewService::notFound);
        if (invite.getExpiresAt().isBefore(Instant.now())) throw new ApiException(HttpStatus.GONE, "link_expired");
        ShopOrder order = orders.findById(invite.getOrderId()).orElseThrow(ReviewService::notFound);
        // A cancelled order (e.g. returned) is not a verified purchase.
        if (order.getStatus() == OrderStatus.CANCELLED) throw notFound();
        return order;
    }

    private static List<String> productIds(ShopOrder o) {
        return o.getItems().stream().map(OrderItem::getProductId).distinct().toList();
    }

    private static ReviewDtos.AdminReview admin(Review r, String customer) {
        return new ReviewDtos.AdminReview(r.getId(), r.getOrderId(), customer, r.getProductId(), r.getProductName(),
                r.getAuthor(), r.getRating(), r.getBody(), r.getStatus().name(), r.getReply(),
                r.getCreatedAt(), r.getPublishedAt());
    }

    static String firstName(String fullName) {
        String[] parts = fullName.trim().split("\\s+");
        return parts.length == 0 ? "" : parts[0];
    }

    /** "Μαρία Κωνσταντίνου" → "Μαρία Κ.": the surname stays private. */
    static String displayName(String fullName) {
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return "Πελάτης";
        if (parts.length == 1) return parts[0];
        return parts[0] + " " + parts[parts.length - 1].substring(0, 1).toUpperCase() + ".";
    }

    private static String clean(String v, int max) {
        if (v == null) return "";
        String t = v.replace("\r\n", "\n").replaceAll("[\\p{Cc}&&[^\\n]]", "").replaceAll("\\n{3,}", "\n\n").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException bad(String code) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, code);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "invalid_link");
    }
}
