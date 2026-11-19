package de.marcschuler.onyxserver.repository;

import de.marcschuler.onyxserver.data.Tag;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TagRepository extends JpaRepository<Tag, UUID> {
}
