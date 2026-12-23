package org.stapledon.api.resolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

import java.util.List;
import java.util.Optional;

import org.stapledon.api.dto.ErrorCode;
import org.stapledon.api.dto.payload.MutationPayloads.RetryGivenUpStripsPayload;
import org.stapledon.api.dto.payload.MutationPayloads.UpdateComicPayload;
import org.stapledon.api.dto.payload.UserError;
import org.stapledon.api.resolver.SourceResolver.SourceView;
import org.stapledon.common.dto.Comic;
import org.stapledon.engine.batch.ArchiveBackfillService;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveProgress;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.management.ComicRecordService;

/**
 * GraphQL resolver for full archives: where a comic's stands, switching it on and off, and trying given-up strips again.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class ArchiveResolver {

    private final ArchiveBackfillService archives;
    private final BackfillStateService backfillState;
    private final ComicRecordService comics;

    /**
     * Where a comic's full archive stands.
     */
    @SchemaMapping(typeName = "Comic", field = "archive")
    public ArchiveProgress archive(Comic comic) {
        return archives.progress(comic).orElse(null);
    }

    /**
     * Whether this instance copies the archive from dev instead of fetching it.
     */
    @SchemaMapping(typeName = "ComicArchive", field = "copiedFromDev")
    public boolean copiedFromDev(ArchiveProgress archive) {
        return archives.isCopiedFromDev();
    }

    /**
     * The source's comics whose full archive is wanted.
     */
    @SchemaMapping(typeName = "Source", field = "fullArchives")
    public List<Comic> fullArchives(SourceView source) {
        return comics.getAllComics().stream().filter(comic -> source.id().equals(comic.getSource()) && archives.isWanted(comic)).toList();
    }

    /**
     * Switches fetching a comic's full archive on or off. A run in progress stops asking for its strips at once.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public UpdateComicPayload setComicFullArchive(@Argument int comicId, @Argument boolean enabled) {
        Optional<Comic> comic = comics.getComic(comicId);
        if (comic.isEmpty()) {
            return new UpdateComicPayload(null, List.of(notFound(comicId)));
        }
        if (archives.isCopiedFromDev()) {
            return new UpdateComicPayload(null, List.of(new UserError("Full archives are copied from dev here; switch it there", "comicId", ErrorCode.VALIDATION_ERROR)));
        }
        if (archives.progress(comic.get()).isEmpty()) {
            return new UpdateComicPayload(null, List.of(new UserError("Its source can't serve a full archive", "comicId", ErrorCode.VALIDATION_ERROR)));
        }
        Optional<Comic> saved = comics.updateComic(comicId, current -> current.toBuilder().fullArchive(enabled).build());
        log.info("AUDIT comic full archive switched: id={}, name={}, enabled={}", comicId, comic.get().getName(), enabled);
        return saved.map(updated -> new UpdateComicPayload(updated, List.of()))
                .orElseGet(() -> new UpdateComicPayload(null, List.of(notFound(comicId))));
    }

    /**
     * Has the next archive run try a comic's given-up strips again.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public RetryGivenUpStripsPayload retryGivenUpStrips(@Argument int comicId) {
        return comics.getComic(comicId).map(comic -> {
            int strips = backfillState.retryArchiveGivenUp(comic);
            log.info("AUDIT given-up strips to be retried: id={}, name={}, strips={}", comicId, comic.getName(), strips);
            return new RetryGivenUpStripsPayload(strips, comic, List.of());
        }).orElseGet(() -> new RetryGivenUpStripsPayload(0, null, List.of(notFound(comicId))));
    }

    private static UserError notFound(int comicId) {
        return new UserError("Comic " + comicId + " not found", "comicId", ErrorCode.COMIC_NOT_FOUND);
    }
}
