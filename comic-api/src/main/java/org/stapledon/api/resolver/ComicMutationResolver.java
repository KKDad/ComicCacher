package org.stapledon.api.resolver;

import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.stereotype.Controller;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.model.ComicNotFoundException;
import org.stapledon.common.model.ComicOperationException;
import org.stapledon.api.dto.ErrorCode;
import org.stapledon.api.dto.payload.MutationPayloads.CreateComicPayload;
import org.stapledon.api.dto.payload.MutationPayloads.DeleteComicPayload;
import org.stapledon.api.dto.payload.MutationPayloads.UpdateComicPayload;
import org.stapledon.api.dto.payload.UserError;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.management.ComicRecordService.FolderMoveException;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.ComicValidator;
import org.stapledon.engine.source.ComicValidator.Problem;
import org.stapledon.engine.source.SourceRegistry;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * GraphQL resolver for the mutations that create, change and delete a comic.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class ComicMutationResolver {

    private final ComicRecordService comicRecords;
    private final ComicValidator validator;
    private final SourceRegistry sources;

    /**
     * Create a new comic. Its id is assigned. A start value given here is recorded as set by an admin.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public CreateComicPayload createComic(@Argument CreateComicInput input) {
        boolean manualStart = input.sourceStartDate() != null || input.firstStripNumber() != null;
        Comic newComic = Comic.builder()
                .name(input.name())
                .author(input.author())
                .description(input.description())
                .enabled(Optional.ofNullable(input.enabled()).orElse(true))
                .active(Optional.ofNullable(input.active()).orElse(true))
                .source(input.source())
                .sourceIdentifier(input.sourceIdentifier())
                .publicationDays(input.publicationDays())
                .firstStripNumber(input.firstStripNumber())
                .lastStripNumber(input.lastStripNumber())
                .sourceStartDate(input.sourceStartDate())
                .startSource(manualStart ? StartSource.MANUAL : null)
                .build();

        List<UserError> errors = toUserErrors(validator.validateNew(newComic));
        if (!errors.isEmpty()) {
            return new CreateComicPayload(null, errors);
        }

        Comic created = comicRecords.createComic(newComic)
                .orElseThrow(ComicOperationException::createFailed);
        log.info("AUDIT comic created: id={}, name={}, source={}/{}", created.getId(), created.getName(), created.getSource(), created.getSourceIdentifier());
        return new CreateComicPayload(created, List.of());
    }

    /**
     * Update an existing comic. Only the fields given change. A new start value is recorded as set by an admin.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public UpdateComicPayload updateComic(@Argument int id, @Argument UpdateComicInput input) {
        Comic existing = comicRecords.getComic(id)
                .orElseThrow(() -> new ComicNotFoundException(id));

        List<UserError> errors = toUserErrors(validator.validateUpdate(existing, withInput(existing, input)));
        if (!errors.isEmpty()) {
            return new UpdateComicPayload(null, errors);
        }

        Comic result;
        try {
            result = comicRecords.editComic(id, current -> withInput(current, input))
                    .orElseThrow(() -> ComicOperationException.updateFailed(id));
        } catch (FolderMoveException e) {
            log.warn("Comic {} not renamed: {}", id, e.getMessage());
            return new UpdateComicPayload(null, List.of(new UserError(e.getMessage(), "input.name", ErrorCode.VALIDATION_ERROR)));
        }
        log.info("AUDIT comic updated: id={}, name={}, changed fields: {}", id, result.getName(), input.changedFields());
        return new UpdateComicPayload(result, List.of());
    }

    /**
     * Delete a comic and its strips. An unknown id and a failure to remove the files are reported as errors.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public DeleteComicPayload deleteComic(@Argument int id) {
        if (comicRecords.getComic(id).isEmpty()) {
            return new DeleteComicPayload(false, List.of(new UserError("Comic " + id + " not found", "id", ErrorCode.COMIC_NOT_FOUND)));
        }
        boolean deleted = comicRecords.deleteComic(id);
        log.info("AUDIT comic delete: id={}, deleted={}", id, deleted);
        List<UserError> errors = deleted ? List.of()
                : List.of(new UserError("The comic could not be deleted from storage. It is still listed; try again.", "id", ErrorCode.INTERNAL_ERROR));
        return new DeleteComicPayload(deleted, errors);
    }

    /**
     * The comic with the fields the input gives.
     */
    private Comic withInput(Comic comic, UpdateComicInput input) {
        Comic.ComicBuilder builder = comic.toBuilder();
        Optional.ofNullable(input.name()).ifPresent(builder::name);
        if (input.name() != null && !input.name().equals(comic.getName())) {
            keptIdentifier(comic).ifPresent(builder::sourceIdentifier);
        }
        Optional.ofNullable(input.author()).ifPresent(builder::author);
        Optional.ofNullable(input.description()).ifPresent(builder::description);
        Optional.ofNullable(input.enabled()).ifPresent(builder::enabled);
        Optional.ofNullable(input.active()).ifPresent(builder::active);
        Optional.ofNullable(input.source()).ifPresent(builder::source);
        Optional.ofNullable(input.sourceIdentifier()).ifPresent(builder::sourceIdentifier);
        Optional.ofNullable(input.publicationDays()).ifPresent(builder::publicationDays);
        Optional.ofNullable(input.firstStripNumber()).ifPresent(builder::firstStripNumber);
        Optional.ofNullable(input.lastStripNumber()).ifPresent(builder::lastStripNumber);
        Optional.ofNullable(input.sourceStartDate()).ifPresent(builder::sourceStartDate);
        if (input.sourceStartDate() != null || input.firstStripNumber() != null) {
            builder.startSource(StartSource.MANUAL);
        }
        return builder.build();
    }

    // Without an identifier, a source finds the comic by its name, so a rename has to keep the one the old name gave
    private Optional<String> keptIdentifier(Comic comic) {
        if (comic.getSourceIdentifier() != null && !comic.getSourceIdentifier().isBlank()) {
            return Optional.empty();
        }
        return sources.find(comic.getSource())
                .map(source -> source.identifierFor(comic))
                .filter(ComicSource::isValidIdentifier);
    }

    private static List<UserError> toUserErrors(List<Problem> problems) {
        return problems.stream()
                .map(problem -> new UserError(problem.message(), "input." + problem.field(), ErrorCode.VALIDATION_ERROR))
                .toList();
    }

    public record CreateComicInput(String name, String author, String description, Boolean enabled, Boolean active, String source,
            String sourceIdentifier, List<DayOfWeek> publicationDays, Integer firstStripNumber, Integer lastStripNumber, LocalDate sourceStartDate) {
    }

    public record UpdateComicInput(String name, String author, String description, Boolean enabled, Boolean active, String source,
            String sourceIdentifier, List<DayOfWeek> publicationDays, Integer firstStripNumber, Integer lastStripNumber, LocalDate sourceStartDate) {

        /** The fields this update sets, with their new values, for the audit log. */
        String changedFields() {
            List<String> changed = new ArrayList<>();
            addIfSet(changed, "name", name);
            addIfSet(changed, "author", author);
            addIfSet(changed, "description", description);
            addIfSet(changed, "enabled", enabled);
            addIfSet(changed, "active", active);
            addIfSet(changed, "source", source);
            addIfSet(changed, "sourceIdentifier", sourceIdentifier);
            addIfSet(changed, "publicationDays", publicationDays);
            addIfSet(changed, "firstStripNumber", firstStripNumber);
            addIfSet(changed, "lastStripNumber", lastStripNumber);
            addIfSet(changed, "sourceStartDate", sourceStartDate);
            return String.join(", ", changed);
        }

        private static void addIfSet(List<String> changed, String field, Object value) {
            if (value != null) {
                changed.add(field + "=" + value);
            }
        }
    }
}
