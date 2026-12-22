package org.stapledon.engine.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.stapledon.engine.management.TestComics.NO_CACHE;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.engine.downloader.DownloaderFacade;

@ExtendWith(MockitoExtension.class)
class ComicAvatarServiceTest {

    @Mock
    private ComicStorageFacade storageFacade;

    @Mock
    private ComicConfigurationService configFacade;

    @Mock
    private DownloaderFacade downloaderFacade;

    private ComicRecordService comics;
    private ComicAvatarService service;
    private ComicItem testComic;

    @BeforeEach
    void setUp() {
        testComic = TestComics.comic();
        when(configFacade.loadComicConfig()).thenReturn(TestComics.config(testComic));
        // Report an avatar for the test comic so refreshComicList() doesn't flag avatarAvailable as stale
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(true);
        comics = new ComicRecordService(storageFacade, configFacade, NO_CACHE);
        service = new ComicAvatarService(comics, storageFacade, downloaderFacade);
    }

    @Test
    void shouldGetAvatar() {
        // Arrange
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getAvatar(any(ComicIdentifier.class))).thenReturn(Optional.of(imageDto));

        // Act
        Optional<ImageDto> result = service.getAvatar(1);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(imageDto);
    }

    @Test
    void fetchAvatarSavesItAndMarksItAvailable() {
        ComicItem noAvatar = testComic.toBuilder().avatarAvailable(false).build();
        comics.updateComic(1, _ -> noAvatar);
        byte[] avatar = {1, 2, 3};
        when(downloaderFacade.downloadAvatar(1, "Test Comic", "gocomics", "testcomic")).thenReturn(Optional.of(avatar));
        when(storageFacade.saveAvatar(ComicIdentifier.from(noAvatar), avatar)).thenReturn(true);

        assertThat(service.fetchAvatar(1)).isTrue();

        assertThat(comics.getComic(1).orElseThrow().isAvatarAvailable()).isTrue();
    }

    @Test
    void fetchAvatarForAnUnknownComicDoesNothing() {
        assertThat(service.fetchAvatar(42)).isFalse();
        verify(downloaderFacade, never()).downloadAvatar(anyInt(), any(), any(), any());
    }

    @Test
    void anEditMadeDuringAFailedAvatarDownloadIsKept() {
        when(downloaderFacade.downloadAvatar(1, "Test Comic", "gocomics", "testcomic")).thenAnswer(_ -> {
            comics.updateComic(1, current -> current.toBuilder().author("Edited").build());
            return Optional.empty();
        });
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(false);

        assertThat(service.fetchAvatar(1)).isFalse();

        ComicItem saved = comics.getComic(1).orElseThrow();
        assertThat(saved.isAvatarAvailable()).isFalse();
        assertThat(saved.getAuthor()).isEqualTo("Edited");
    }
}
