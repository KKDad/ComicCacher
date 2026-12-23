package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.stapledon.api.dto.ErrorCode;
import org.stapledon.api.dto.payload.MutationPayloads.CreateComicPayload;
import org.stapledon.api.dto.payload.MutationPayloads.DeleteComicPayload;
import org.stapledon.api.dto.payload.MutationPayloads.UpdateComicPayload;
import org.stapledon.api.dto.payload.UserError;
import org.stapledon.api.resolver.ComicMutationResolver.CreateComicInput;
import org.stapledon.api.resolver.ComicMutationResolver.UpdateComicInput;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.StartSource;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.ComicValidator;
import org.stapledon.engine.source.ComicValidator.Problem;
import org.stapledon.engine.source.SourceRegistry;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Tests for creating, changing and deleting comics.
 */
@ExtendWith(MockitoExtension.class)
class ComicMutationResolverTest {

    @Mock
    private ComicRecordService comicRecords;

    @Mock
    private ComicValidator validator;

    @Mock
    private SourceRegistry sources;

    @InjectMocks
    private ComicMutationResolver resolver;

    private final Comic testComic = Comic.builder().id(1).name("Test Comic").newest(LocalDate.of(2026, 3, 15)).oldest(LocalDate.of(2026, 2, 13)).enabled(true).build();

    private static CreateComicInput createInput(String name) {
        return new CreateComicInput(name, "Author", "About", null, null, "gocomics", "slug", List.of(DayOfWeek.SUNDAY), null, null, null);
    }

    private static UpdateComicInput emptyUpdate() {
        return new UpdateComicInput(null, null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void createComicPassesEveryInputField() {
        when(validator.validateNew(any())).thenReturn(List.of());
        when(comicRecords.createComic(any())).thenAnswer(inv -> Optional.of(((Comic) inv.getArgument(0)).toBuilder().id(7).build()));
        CreateComicInput input = new CreateComicInput("Freefall", "Mark Stanley", "Space", false, false, "freefall", "freefall",
                List.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), 1, 4000, null);

        CreateComicPayload payload = resolver.createComic(input);

        ArgumentCaptor<Comic> saved = ArgumentCaptor.forClass(Comic.class);
        verify(comicRecords).createComic(saved.capture());
        Comic comic = saved.getValue();
        assertThat(comic.getId()).isZero();
        assertThat(comic.getName()).isEqualTo("Freefall");
        assertThat(comic.getAuthor()).isEqualTo("Mark Stanley");
        assertThat(comic.getDescription()).isEqualTo("Space");
        assertThat(comic.isEnabled()).isFalse();
        assertThat(comic.isActive()).isFalse();
        assertThat(comic.getSource()).isEqualTo("freefall");
        assertThat(comic.getSourceIdentifier()).isEqualTo("freefall");
        assertThat(comic.getPublicationDays()).containsExactly(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
        assertThat(comic.getFirstStripNumber()).isEqualTo(1);
        assertThat(comic.getLastStripNumber()).isEqualTo(4000);
        assertThat(comic.getStartSource()).isEqualTo(StartSource.MANUAL);
        assertThat(payload.comic().getId()).isEqualTo(7);
        assertThat(payload.errors()).isEmpty();
    }

    @Test
    void createComicDefaultsToEnabledActiveAndNoStart() {
        when(validator.validateNew(any())).thenReturn(List.of());
        when(comicRecords.createComic(any())).thenAnswer(inv -> Optional.of(inv.getArgument(0)));

        Comic comic = resolver.createComic(createInput("New Comic")).comic();

        assertThat(comic.isEnabled()).isTrue();
        assertThat(comic.isActive()).isTrue();
        assertThat(comic.getStartSource()).isNull();
    }

    @Test
    void createComicReportsValidationProblemsWithoutSaving() {
        when(validator.validateNew(any())).thenReturn(List.of(new Problem("sourceIdentifier", "bad slug")));

        CreateComicPayload payload = resolver.createComic(createInput("New Comic"));

        assertThat(payload.comic()).isNull();
        assertThat(payload.errors()).singleElement().satisfies(error -> {
            assertThat(error.field()).isEqualTo("input.sourceIdentifier");
            assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        });
        verify(comicRecords, never()).createComic(any());
    }

    private void givenUpdatesApplyTo(Comic current) {
        when(comicRecords.editComic(eq(1), any())).thenAnswer(inv -> Optional.of(inv.<UnaryOperator<Comic>>getArgument(1).apply(current)));
    }

    @ParameterizedTest
    @CsvSource({
        "true, true, ",
        "true, false, INTERNAL_ERROR",
        "false, false, COMIC_NOT_FOUND"
    })
    void deleteComicReportsWhyItFailed(boolean exists, boolean deleted, ErrorCode code) {
        when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic).filter(_ -> exists));
        if (exists) {
            when(comicRecords.deleteComic(1)).thenReturn(deleted);
        }

        DeleteComicPayload payload = resolver.deleteComic(1);

        assertThat(payload.success()).isEqualTo(deleted);
        assertThat(payload.errors()).extracting(UserError::code).isEqualTo(Optional.ofNullable(code).map(List::of).orElse(List.of()));
    }

    @Test
    void updateComicAppliesOnlyGivenFields() {
        when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic.toBuilder().author("Kept").build()));
        when(validator.validateUpdate(any(), any())).thenReturn(List.of());
        givenUpdatesApplyTo(testComic.toBuilder().author("Kept").newest(LocalDate.of(2026, 9, 28)).build());
        UpdateComicInput input = new UpdateComicInput(null, null, null, false, false, null, null, List.of(DayOfWeek.SUNDAY), null, null,
                LocalDate.of(1985, 11, 18));

        UpdateComicPayload payload = resolver.updateComic(1, input);

        Comic comic = payload.comic();
        assertThat(comic.getAuthor()).isEqualTo("Kept");
        // Recorded by a download after the resolver first read the comic
        assertThat(comic.getNewest()).isEqualTo(LocalDate.of(2026, 9, 28));
        assertThat(comic.getName()).isEqualTo("Test Comic");
        assertThat(comic.isEnabled()).isFalse();
        assertThat(comic.isActive()).isFalse();
        assertThat(comic.getPublicationDays()).containsExactly(DayOfWeek.SUNDAY);
        assertThat(comic.getSourceStartDate()).isEqualTo(LocalDate.of(1985, 11, 18));
        assertThat(comic.getStartSource()).isEqualTo(StartSource.MANUAL);
    }

    @Test
    void updateComicWithoutStartKeepsItsOrigin() {
        when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic.toBuilder().startSource(StartSource.DETECTED).build()));
        when(validator.validateUpdate(any(), any())).thenReturn(List.of());
        givenUpdatesApplyTo(testComic.toBuilder().startSource(StartSource.DETECTED).build());

        Comic comic = resolver.updateComic(1, emptyUpdate()).comic();

        assertThat(comic.getStartSource()).isEqualTo(StartSource.DETECTED);
    }

    @Test
    void updateComicReportsValidationProblemsWithoutSaving() {
        when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic));
        when(validator.validateUpdate(any(), any())).thenReturn(List.of(new Problem("name", "taken")));

        UpdateComicPayload payload = resolver.updateComic(1, emptyUpdate());

        assertThat(payload.comic()).isNull();
        assertThat(payload.errors()).extracting(error -> error.field()).containsExactly("input.name");
        verify(comicRecords, never()).editComic(anyInt(), any());
    }

    @ParameterizedTest
    @CsvSource({
        ", oldname, oldname",
        "kept, oldname, kept",
        ", 'bad&name', "
    })
    void renamingKeepsTheIdentifierTheSourceTookFromTheOldName(String stored, String derived, String expected) {
        Comic existing = testComic.toBuilder().name("Old Name").source("gocomics").sourceIdentifier(stored).build();
        when(comicRecords.getComic(1)).thenReturn(Optional.of(existing));
        when(validator.validateUpdate(any(), any())).thenReturn(List.of());
        givenUpdatesApplyTo(existing);
        if (stored == null) {
            ComicSource source = mock(ComicSource.class);
            when(source.identifierFor(existing)).thenReturn(derived);
            when(sources.find("gocomics")).thenReturn(Optional.of(source));
        }

        Comic comic = resolver.updateComic(1, renameTo("New Name")).comic();

        assertThat(comic.getName()).isEqualTo("New Name");
        assertThat(comic.getSourceIdentifier()).isEqualTo(expected);
    }

    @Test
    void renameThatCannotMoveTheFolderIsAnErrorOnTheName() {
        when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic));
        when(validator.validateUpdate(any(), any())).thenReturn(List.of());
        when(comicRecords.editComic(eq(1), any())).thenThrow(new ComicRecordService.FolderMoveException("taken"));

        UpdateComicPayload payload = resolver.updateComic(1, renameTo("New Name"));

        assertThat(payload.comic()).isNull();
        assertThat(payload.errors()).singleElement().satisfies(error -> {
            assertThat(error.field()).isEqualTo("input.name");
            assertThat(error.message()).isEqualTo("taken");
        });
    }

    private static UpdateComicInput renameTo(String name) {
        return new UpdateComicInput(name, null, null, null, null, null, null, null, null, null, null);
    }
}
