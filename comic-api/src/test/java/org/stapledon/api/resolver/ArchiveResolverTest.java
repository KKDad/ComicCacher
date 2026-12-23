package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.stapledon.api.dto.ErrorCode;
import org.stapledon.common.dto.Comic;
import org.stapledon.engine.batch.ArchiveBackfillService;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveProgress;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveStatus;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.management.ComicRecordService;

import java.util.Optional;
import java.util.function.UnaryOperator;

@ExtendWith(MockitoExtension.class)
class ArchiveResolverTest {

    private static final Comic COMIC = Comic.builder().id(1).name("xkcd").source("xkcd").build();

    @Mock
    private ArchiveBackfillService archives;

    @Mock
    private BackfillStateService backfillState;

    @Mock
    private ComicRecordService comics;

    @InjectMocks
    private ArchiveResolver resolver;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void savesTheSwitchOnTheComic(boolean enabled) {
        when(comics.getComic(1)).thenReturn(Optional.of(COMIC));
        when(archives.progress(COMIC)).thenReturn(Optional.of(new ArchiveProgress(ArchiveStatus.OFF, null, null, 0)));
        when(comics.updateComic(eq(1), any())).thenAnswer(call -> Optional.of(call.<UnaryOperator<Comic>>getArgument(1).apply(COMIC)));

        assertThat(resolver.setComicFullArchive(1, enabled).comic().getFullArchive()).isEqualTo(enabled);
    }

    @Test
    void refusesASourceWithoutArchives() {
        when(comics.getComic(1)).thenReturn(Optional.of(COMIC));
        when(archives.progress(COMIC)).thenReturn(Optional.empty());

        assertThat(resolver.setComicFullArchive(1, true).errors()).singleElement().satisfies(error -> assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_ERROR));
        verify(comics, never()).updateComic(eq(1), any());
    }

    @Test
    void reportsAComicDeletedMeanwhile() {
        when(comics.getComic(1)).thenReturn(Optional.of(COMIC));
        when(archives.progress(COMIC)).thenReturn(Optional.of(new ArchiveProgress(ArchiveStatus.OFF, null, null, 0)));
        when(comics.updateComic(eq(1), any())).thenReturn(Optional.empty());

        assertThat(resolver.setComicFullArchive(1, true).errors()).singleElement().satisfies(error -> assertThat(error.code()).isEqualTo(ErrorCode.COMIC_NOT_FOUND));
    }
}
