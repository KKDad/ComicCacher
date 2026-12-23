package org.stapledon.common.dto;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.FieldDefaults;

@AllArgsConstructor
@Builder(toBuilder = true)
@Getter
@Setter
@NoArgsConstructor
@ToString(onlyExplicitlyIncluded = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Comic implements Comparable<Comic> {
    @ToString.Include
    int id;

    @ToString.Include
    String name;

    String author;
    LocalDate oldest;
    LocalDate newest;

    @Builder.Default
    boolean enabled = true;

    String description;

    @Builder.Default
    boolean avatarAvailable = false;

    String source;
    String sourceIdentifier;
    List<DayOfWeek> publicationDays; // Days comic publishes (null/empty = daily)

    @Builder.Default
    boolean active = true; // Whether new strips are downloaded and backfilled for this comic

    Integer firstStripNumber; // Lowest known strip number (for indexed comics, usually 1)
    Integer lastStripNumber; // Highest downloaded strip number (for indexed comics)

    LocalDate sourceStartDate; // First strip date the source has (daily comics); backfill never scans before it
    Boolean fullArchive; // Whether its whole archive is fetched, where the source can serve it (null = the source's setting)

    StartSource startSource; // Where sourceStartDate / firstStripNumber came from (null = unknown)

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        var comic = (Comic) o;
        return getId() == comic.getId()
                && getName().equals(comic.getName());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getId(), getName());
    }

    @Override
    public int compareTo(Comic other) {
        return Comparator.comparing(Comic::getName,
                                   Comparator.nullsFirst(String::compareTo))
                        .compare(this, other);
    }
}
