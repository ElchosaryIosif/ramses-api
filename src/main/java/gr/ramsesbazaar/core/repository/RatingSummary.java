package gr.ramsesbazaar.core.repository;

/** Number of published reviews of a product and their average rating (null when there are none). */
public record RatingSummary(Long count, Double average) {

    public boolean any() {
        return count != null && count > 0 && average != null;
    }
}
