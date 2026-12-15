package gr.ramsesbazaar.core.repository;

import gr.ramsesbazaar.core.entity.ReviewInvite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReviewInviteRepository extends JpaRepository<ReviewInvite, UUID> {

    Optional<ReviewInvite> findByTokenHash(String tokenHash);
}
