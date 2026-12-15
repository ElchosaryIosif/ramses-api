package gr.ramsesbazaar.core.repository;

import gr.ramsesbazaar.core.entity.ShopOrder;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ShopOrderRepository extends JpaRepository<ShopOrder, UUID> {

    List<ShopOrder> findAllByOrderByCreatedAtDesc(Pageable page);

    /**
     * Orders shipped in the window that still need a review invite: none sent yet, and fewer
     * than {@code maxAttempts} failed tries.
     */
    @Query("select o.id from ShopOrder o where o.status = gr.ramsesbazaar.core.entity.OrderStatus.SHIPPED "
            + "and o.shippedAt <= :shippedBefore and o.shippedAt > :shippedAfter "
            + "and not exists (select i from ReviewInvite i where i.orderId = o.id "
            + "and (i.sentAt is not null or i.attempts >= :maxAttempts))")
    List<UUID> dueForReviewInvite(@Param("shippedBefore") Instant shippedBefore,
                                  @Param("shippedAfter") Instant shippedAfter,
                                  @Param("maxAttempts") int maxAttempts);
}
