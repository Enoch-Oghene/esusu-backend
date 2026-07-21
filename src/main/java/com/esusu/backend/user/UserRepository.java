package com.esusu.backend.user;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * JPA repository for {@link User}. First repository in the codebase —
 * per spec §3, repositories arrive on demand rather than upfront.
 *
 * <p>Query methods only expose what's needed today:
 * <ul>
 *   <li>{@link #findByPhone} — signup/login lookup</li>
 *   <li>{@link #existsByPhone} — signup uniqueness check</li>
 * </ul>
 * Additional finders join their consumers as later phases need them.
 */
@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByPhone(String phone);

    boolean existsByPhone(String phone);
}
