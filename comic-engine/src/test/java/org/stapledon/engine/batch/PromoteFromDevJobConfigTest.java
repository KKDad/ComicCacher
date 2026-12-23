package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.util.ReflectionTestUtils.setField;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import java.lang.reflect.Method;
import java.util.Arrays;

import org.stapledon.engine.batch.config.ComicDownloadJobConfig;
import org.stapledon.engine.batch.config.PromoteFromDevJobConfig;
import org.stapledon.engine.batch.scheduler.CatchUpWeight;
import org.stapledon.engine.promotion.ArchivePromotionService;
import org.stapledon.engine.promotion.ArchivePromotionService.ArchivePromotionResult;
import org.stapledon.engine.promotion.DevInstance;
import org.stapledon.engine.promotion.DevPromotionService;
import org.stapledon.engine.promotion.DevPromotionService.PromotionResult;
import org.stapledon.engine.source.SourceRegistry;

class PromoteFromDevJobConfigTest {

    private ArchivePromotionService archives;
    private DevPromotionService promotionService;
    private PromoteFromDevJobConfig config;

    @BeforeEach
    void setUp() {
        archives = mock(ArchivePromotionService.class);
        when(archives.promote(any(), any())).thenReturn(new ArchivePromotionResult(0, 0));
        promotionService = mock(DevPromotionService.class);
        config = new PromoteFromDevJobConfig(archives, mock(DevInstance.class), promotionService, mock(SourceRegistry.class));
        setField(config, "defaultDays", 1);
    }

    @Test
    void catchUpWeight_runsBeforeTheDownloadsMakeupRun() {
        // After a restart that missed both, promotion must copy dev's strips before the download fetches them
        assertThat(catchUpWeight(PromoteFromDevJobConfig.class, "promoteFromDevJobScheduler"))
                .isLessThan(catchUpWeight(ComicDownloadJobConfig.class, "comicDownloadJobScheduler"))
                .isLessThan(CatchUpWeight.DEFAULT);
        assertThat(catchUpWeight(ComicDownloadJobConfig.class, "comicDownloadJobScheduler")).isLessThan(CatchUpWeight.DEFAULT);
    }

    private static int catchUpWeight(Class<?> config, String beanMethod) {
        Method method = Arrays.stream(config.getDeclaredMethods())
                .filter(m -> m.getName().equals(beanMethod))
                .findFirst()
                .orElseThrow();
        CatchUpWeight weight = method.getAnnotation(CatchUpWeight.class);
        return weight == null ? CatchUpWeight.DEFAULT : weight.value();
    }

    @Test
    void noParameters_promotesTheDefaultDays() throws Exception {
        when(promotionService.promote(anyInt(), any(), any())).thenReturn(new PromotionResult(true, 1, 1, 0, 0, 0, 0));

        Tasklet tasklet = config.promoteFromDevTasklet(null, null, null);

        assertThat(tasklet.execute(null, null)).isEqualTo(RepeatStatus.FINISHED);
        verify(promotionService).promote(1, null, null);
    }

    @Test
    void parameters_arePassedOn() throws Exception {
        when(promotionService.promote(anyInt(), any(), any())).thenReturn(new PromotionResult(true, 0, 0, 0, 0, 0, 0));

        config.promoteFromDevTasklet("7", "gocomics", "42").execute(null, null);

        verify(promotionService).promote(7, "gocomics", 42);
        verify(archives).promote("gocomics", 42);
    }

    @Test
    void failedStrips_failTheStep() {
        when(promotionService.promote(anyInt(), any(), any())).thenReturn(new PromotionResult(true, 1, 3, 0, 0, 2, 0));
        when(archives.promote(any(), any())).thenReturn(new ArchivePromotionResult(10, 1));

        Tasklet tasklet = config.promoteFromDevTasklet("1", null, null);

        assertThatThrownBy(() -> tasklet.execute(null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("3 strip(s)");
    }
}
