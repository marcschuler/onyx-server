package de.marcschuler.onyxserver.data;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.UUID;

@Entity
@Data
public class Tag {
    @Id
    private UUID id;

    @Column(unique = true, nullable = false)
    @Size(min = 3,max = 16)
    private String name;
}
