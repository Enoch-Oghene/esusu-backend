package com.esusu.backend.group;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;


@Repository
public interface GroupRepository extends JpaRepository<Group, UUID> {

    /** Backing query for the public browse endpoint. Pageable so the list stays bounded. */
    Page<Group> findByVisibilityAndStatus(GroupVisibility visibility, GroupStatus status, Pageable pageable);

    /** For "my groups" — the user is the group's creator. */
    List<Group> findByCreatorId(UUID creatorId);
}
