package gr.ramsesbazaar.core.dto;

import gr.ramsesbazaar.core.entity.Review;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of /api/reviews. */
public final class ReviewDtos {

    private ReviewDtos() {
    }

    @Schema(description = "What a review invite link opens: the order's products and which are reviewed already.")
    public record Invite(String firstName, String suggestedAuthor, Instant expiresAt, List<InviteItem> items) {
    }

    public record InviteItem(String productId, String name, String image, String slug, boolean reviewed) {
    }

    @Schema(description = "A review sent from an invite link. `website` is a honeypot and stays empty.")
    public record Submit(String productId, Integer rating, String body, String author, String website) {
    }

    @Schema(description = "A product's published reviews, newest first, with their count and average rating.")
    public record ProductReviews(long count, Double average, List<PublicReview> reviews) {
    }

    public record PublicReview(UUID id, String author, int rating, String body, String reply, Instant createdAt) {
        public static PublicReview from(Review r) {
            return new PublicReview(r.getId(), r.getAuthor(), r.getRating(), r.getBody(), r.getReply(),
                    r.getCreatedAt());
        }
    }

    @Schema(description = "A review as the admin panel sees it.")
    public record AdminReview(UUID id, UUID orderId, String customerName, String productId, String productName,
                              String author, int rating, String body, String status, String reply,
                              Instant createdAt, Instant publishedAt) {
    }

    @Schema(description = "Publish or reject a review, and/or set the shop's public reply. Omitted fields stay as they are.")
    public record Moderate(String status, String reply) {
    }
}
