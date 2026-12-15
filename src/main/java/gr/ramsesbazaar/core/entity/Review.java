package gr.ramsesbazaar.core.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/** A customer's review of one product they bought; see V2__reviews.sql. */
@Entity
@Table(name = "review")
@Getter
@Setter
@NoArgsConstructor
public class Review {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID orderId;

    /** No foreign key: a product can leave the catalogue and its reviews stay. */
    @Column(nullable = false)
    private String productId;

    /** The product's name when it was bought, for the admin panel. */
    @Column(nullable = false)
    private String productName;

    /** As shown on the site, e.g. "Μαρία Κ.". */
    @Column(nullable = false)
    private String author;

    @Column(nullable = false)
    private int rating;

    @Column(nullable = false)
    private String body = "";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReviewStatus status = ReviewStatus.PENDING;

    /** The shop's public answer, shown under the review. */
    @Column(nullable = false)
    private String reply = "";

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant publishedAt;
}
