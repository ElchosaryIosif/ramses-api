package gr.ramsesbazaar.core.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/** The emailed link that lets one order's customer review what they bought; see V2__reviews.sql. */
@Entity
@Table(name = "review_invite")
@Getter
@Setter
@NoArgsConstructor
public class ReviewInvite {

    @Id
    private UUID orderId;

    /** SHA-256 of the token in the link, hex. The token itself is never stored. */
    @Column(nullable = false, unique = true)
    private String tokenHash;

    /** Emails tried so far; a new token is made for each try. */
    @Column(nullable = false)
    private int attempts;

    private Instant sentAt;

    @Column(nullable = false)
    private Instant expiresAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
}
