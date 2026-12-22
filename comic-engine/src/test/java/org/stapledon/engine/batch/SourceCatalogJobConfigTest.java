package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.util.ReflectionTestUtils.setField;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.stapledon.engine.batch.config.SourceCatalogJobConfig;
import org.stapledon.engine.source.CatalogDetailsService;
import org.stapledon.engine.source.CatalogRefreshService;
import org.stapledon.engine.source.CatalogRefreshService.RefreshResult;
import org.stapledon.engine.source.CatalogRefreshService.RefreshStatus;
import org.stapledon.engine.source.CatalogThumbnailService;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.SourceCatalog;
import org.stapledon.engine.source.SourceRegistry;
import org.stapledon.engine.source.StartDetectionService;

class SourceCatalogJobConfigTest {

    private SourceRegistry registry;
    private CatalogRefreshService refreshes;
    private StartDetectionService startDetection;
    private CatalogDetailsService details;
    private CatalogThumbnailService thumbnails;
    private SourceCatalogJobConfig config;

    @BeforeEach
    void setUp() {
        registry = mock(SourceRegistry.class);
        refreshes = mock(CatalogRefreshService.class);
        startDetection = mock(StartDetectionService.class);
        details = mock(CatalogDetailsService.class);
        thumbnails = mock(CatalogThumbnailService.class);
        List<ComicSource> sources = List.of(source("alpha"), source("beta"));
        when(registry.all()).thenReturn(sources);
        config = new SourceCatalogJobConfig(registry, refreshes, startDetection, details, thumbnails);
        setField(config, "maxAgeDays", 7);
        setField(config, "startDetectPerRun", 5);
        setField(config, "thumbnailMaxAgeDays", 30);
        setField(config, "detailsPerRun", 100);
        setField(config, "thumbnailsPerRun", 50);
    }

    private static ComicSource source(String id) {
        ComicSource source = mock(ComicSource.class);
        when(source.id()).thenReturn(id);
        when(source.catalog()).thenReturn(Optional.of(mock(SourceCatalog.class)));
        return source;
    }

    private static RefreshResult refreshed() {
        return new RefreshResult(RefreshStatus.REFRESHED, null, null);
    }

    private RepeatStatus run(Tasklet tasklet) throws Exception {
        return tasklet.execute(null, null);
    }

    @Test
    void refreshesOnlyDueCatalogs() throws Exception {
        when(refreshes.isStale("alpha", Duration.ofDays(7))).thenReturn(true);
        when(refreshes.isStale("beta", Duration.ofDays(7))).thenReturn(false);
        when(refreshes.refresh("alpha")).thenReturn(refreshed());

        assertThat(run(config.sourceCatalogTasklet(null, null))).isEqualTo(RepeatStatus.FINISHED);

        verify(refreshes).refresh("alpha");
        verify(refreshes, never()).refresh("beta");
        verify(startDetection).detectMissingStarts(5);
        verify(details).fetchDueDetails(100);
        verify(thumbnails).purge(Duration.ofDays(30));
        verify(thumbnails).prefetchDue(50);
    }

    @Test
    void aScheduledRunIsDueForACatalogOrForBackgroundWork() {
        assertThat(config.anyWorkDue()).isFalse();

        when(details.hasDueBackgroundWork()).thenReturn(true);
        assertThat(config.anyWorkDue()).isTrue();

        when(details.hasDueBackgroundWork()).thenReturn(false);
        when(refreshes.isStale("beta", Duration.ofDays(7))).thenReturn(true);
        assertThat(config.anyWorkDue()).isTrue();
    }

    @Test
    void forceRefreshesTheNamedSourceOnly() throws Exception {
        when(refreshes.refresh("beta")).thenReturn(refreshed());

        run(config.sourceCatalogTasklet("beta", "true"));

        verify(refreshes).refresh("beta");
        verify(refreshes, never()).refresh("alpha");
        verify(refreshes, never()).isStale(anyString(), any());
    }

    @Test
    void aFailedRefreshFailsTheStepAfterTheRest() {
        when(refreshes.refresh(anyString())).thenReturn(new RefreshResult(RefreshStatus.FAILED, null, "HTTP 503"));

        assertThatThrownBy(() -> run(config.sourceCatalogTasklet("ALL", "true"))).isInstanceOf(IllegalStateException.class);
        verify(refreshes).refresh("alpha");
        verify(refreshes).refresh("beta");
        verify(startDetection).detectMissingStarts(anyInt());
    }
}
