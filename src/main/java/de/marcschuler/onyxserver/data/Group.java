package de.marcschuler.onyxserver.data;

import de.marcschuler.onyxserver.data.file.File;
import jakarta.persistence.*;
import lombok.Data;

import java.util.List;
import java.util.UUID;

@Entity(name = "SERVER_GROUP")
@Data
public class Group implements Comparable<Group> {
    @Id
    @GeneratedValue
    private UUID id;
    private String name;
    private String description;


    @OneToOne
    private File icon;

    private int priority;

    @ManyToMany(fetch = FetchType.EAGER)
    private List<Group> inheritsFrom;

    private boolean labeled;

    @Override
    public int compareTo(Group o) {
        return Integer.compare(this.priority, o.priority);
    }
}
