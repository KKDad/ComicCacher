package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.graphql.ExecutionGraphQlResponse;
import org.springframework.graphql.data.method.annotation.support.AnnotatedControllerConfigurer;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.graphql.execution.DefaultBatchLoaderRegistry;
import org.springframework.graphql.execution.DefaultExecutionGraphQlService;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest;
import org.stapledon.api.config.GraphQlScalarConfig;
import org.stapledon.api.resolver.dataloader.ComicDataLoaderRegistrar;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ComicNavigationResult;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.StripLoaderKey;
import org.stapledon.common.dto.StripLoaderKey.DateStripKey;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.management.StripQueryService;
import org.stapledon.metrics.collector.AccessMetricsCollector;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs a query against the real schema to count the calls its strips cost.
 */
class ComicStripBatchingTest {

    private static final LocalDate DAY = LocalDate.of(2026, 3, 1);

    private final ComicRecordService comicRecords = mock(ComicRecordService.class);
    private final StripQueryService stripQueries = mock(StripQueryService.class);

    @Test
    void theReadersCalendarLoadsAllItsDatesInOneCall() throws IOException {
        when(comicRecords.getComic(1)).thenReturn(Optional.of(ComicItem.builder().id(1).name("Test Comic").enabled(true).build()));
        when(stripQueries.getComicStripsWithNavigation(any())).thenAnswer(invocation -> invocation.<Set<StripLoaderKey>>getArgument(0).stream()
                .collect(Collectors.toMap(Function.identity(), key -> strip(((DateStripKey) key).date()))));

        ExecutionGraphQlResponse response = execute("""
                { comic(id: 1) {
                    early: strips(dates: ["2026-03-01", "2026-03-02"]) { date available }
                    late: strips(dates: ["2026-03-03", "2026-03-02", "2026-03-03"]) { date available }
                } }""");

        assertThat(response.getErrors()).isEmpty();
        // Each list keeps the order asked for, repeated dates included
        assertThat(response.<Map<String, Object>>getData()).isEqualTo(Map.of("comic", Map.of(
                "early", List.of(Map.of("date", "2026-03-01", "available", true), Map.of("date", "2026-03-02", "available", false)),
                "late", List.of(Map.of("date", "2026-03-03", "available", true), Map.of("date", "2026-03-02", "available", false),
                        Map.of("date", "2026-03-03", "available", true)))));
        verify(stripQueries).getComicStripsWithNavigation(Set.of(key(DAY), key(DAY.plusDays(1)), key(DAY.plusDays(2))));
        verifyNoMoreInteractions(stripQueries);
    }

    private static StripLoaderKey key(LocalDate date) {
        return new DateStripKey(1, "Test Comic", date);
    }

    /** Every date has a strip but March 2nd. */
    private static ComicNavigationResult strip(LocalDate date) {
        return date.equals(DAY.plusDays(1)) ? ComicNavigationResult.notFound("NOT_AVAILABLE", date, null, null)
                : ComicNavigationResult.found(ImageDto.builder().imageDate(date).build(), null, null);
    }

    private ExecutionGraphQlResponse execute(String document) throws IOException {
        BatchLoaderRegistry loaders = new DefaultBatchLoaderRegistry();
        new ComicDataLoaderRegistrar(stripQueries, loaders).registerLoaders();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(ComicResolver.class,
                    () -> new ComicResolver(comicRecords, stripQueries, mock(AccessMetricsCollector.class), new ComicVisibility(), ""));
            context.refresh();
            AnnotatedControllerConfigurer resolvers = new AnnotatedControllerConfigurer();
            resolvers.setApplicationContext(context);
            resolvers.afterPropertiesSet();
            GraphQlSource source = GraphQlSource.schemaResourceBuilder()
                    .schemaResources(new PathMatchingResourcePatternResolver().getResources("classpath:graphql/**/*.graphql"))
                    .configureRuntimeWiring(new GraphQlScalarConfig().runtimeWiringConfigurer())
                    .configureRuntimeWiring(resolvers)
                    .build();
            DefaultExecutionGraphQlService service = new DefaultExecutionGraphQlService(source);
            service.addDataLoaderRegistrar(loaders);
            return service.execute(new DefaultExecutionGraphQlRequest(document, null, null, null, "test", null)).block();
        }
    }
}
