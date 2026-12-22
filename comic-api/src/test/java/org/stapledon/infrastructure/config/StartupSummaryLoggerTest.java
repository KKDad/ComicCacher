package org.stapledon.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.engine.batch.BatchJobBaseConfig;
import org.stapledon.engine.batch.scheduler.DailyJobScheduler;

import java.util.List;

@ExtendWith(OutputCaptureExtension.class)
class StartupSummaryLoggerTest {

    @Test
    void listsEveryJobWithItsScheduleOrAsDisabled(CapturedOutput output) {
        CacheProperties cacheProperties = CacheProperties.builder().location("cache").config("comics.json").usersConfig("users.json")
                .preferencesConfig("preferences.json").build();
        DailyJobScheduler backfill = mock(DailyJobScheduler.class);
        when(backfill.getJobName()).thenReturn("ComicBackfillJob");
        when(backfill.getCronExpression()).thenReturn("0 30 7-19/2 * * ?");
        when(backfill.getTimezone()).thenReturn("America/Toronto");

        new StartupSummaryLogger(new MockEnvironment(), new BuildVersion(), cacheProperties, DownloaderProperties.builder().build(), List.of(backfill)).logSummary();

        assertThat(output).contains("Job ComicBackfillJob: cron=0 30 7-19/2 * * ? (America/Toronto)");
        assertThat(BatchJobBaseConfig.KNOWN_JOBS).filteredOn(job -> !job.equals("ComicBackfillJob"))
                .allSatisfy(job -> assertThat(output).contains("Job " + job + ": disabled"));
    }
}
