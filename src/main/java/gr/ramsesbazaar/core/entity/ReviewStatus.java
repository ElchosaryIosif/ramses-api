package gr.ramsesbazaar.core.entity;

public enum ReviewStatus {
    /** Waiting for the shop to read it. */
    PENDING,
    PUBLISHED,
    /** Spam, insults or personal data. Never for being negative. */
    REJECTED
}
