package de.marcschuler.onyxserver.data;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Section {
    @Id
    @GeneratedValue
    private UUID id;
    @Column(length = 32)
    private String name;

    @Size(max = 32)
    private String password;

    @ManyToMany(fetch = FetchType.EAGER)
    private List<Tag> tags = new ArrayList<>();

    @OneToMany(
            cascade = CascadeType.ALL,
            fetch = FetchType.EAGER
    )
    // nullable = false: the column is NOT NULL, so Hibernate must write it with the insert, not set it afterwards
    @JoinColumn(name = "section_id", nullable = false)
    @OrderColumn(name = "channel_order")
    private List<Channel> channels = new ArrayList<>();

    @ManyToOne(optional = false)
    @ToString.Exclude
    @JsonIgnore
    @JoinColumn(name = "server_id", insertable = false, updatable = false)
    private Server server;
}
