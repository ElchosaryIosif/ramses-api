package gr.ramsesbazaar.core.repository;

import gr.ramsesbazaar.core.entity.Review;
import gr.ramsesbazaar.core.entity.ReviewStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ReviewRepository extends JpaRepository<Review, UUID> {

    @Query("select new gr.ramsesbazaar.core.repository.RatingSummary(count(r), avg(r.rating)) "
            + "from Review r where r.productId = :productId and r.status = gr.ramsesbazaar.core.entity.ReviewStatus.PUBLISHED")
    RatingSummary summary(@Param("productId") String productId);

    List<Review> findByProductIdAndStatusOrderByCreatedAtDesc(String productId, ReviewStatus status, Pageable page);

    List<Review> findByOrderId(UUID orderId);

    List<Review> findAllByOrderByCreatedAtDesc(Pageable page);
}
