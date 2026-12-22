package org.stapledon;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.tester.AutoConfigureHttpGraphQlTester;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.storage.ComicIndexService;
import org.stapledon.engine.storage.StripNumberIndexService;
import org.stapledon.infrastructure.security.JwtTokenUtil;
import org.stapledon.metrics.collector.StorageMetricsCollector;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Objects;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.ObjectMapper;

/**
 * The one Spring context for integration tests. Spring caches a context by its configuration, so every subclass that adds none of its own
 * reuses it. A class that adds properties, mocks or a nested test configuration starts another one.
 */
@Slf4j
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@AutoConfigureHttpGraphQlTester
@ActiveProfiles("integration")
@Getter
public abstract class AbstractSpringIntegrationTest {

    // Integration test comics
    protected static final int TEST_COMIC_ID = 1;
    protected static final String TEST_COMIC_NAME = "Test Comic";
    protected static final LocalDate TEST_COMIC_OLDEST_DATE = LocalDate.of(2023, 1, 1);
    protected static final LocalDate TEST_COMIC_NEWEST_DATE = LocalDate.of(2024, 5, 19);
    private static final int SECOND_COMIC_ID = 2;

    // Integration test users
    protected static final String TEST_USER = "testuser";
    protected static final String TEST_ADMIN_USER = "adminuser";

    @Autowired
    protected StapledonAccountGivens givens;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected StorageMetricsCollector storageMetricsCollector;

    @Autowired
    protected JwtTokenUtil jwtTokenUtil;

    @Autowired
    private ComicRecordService sharedComics;

    @Autowired
    private ComicIndexService sharedIndex;

    @Autowired
    private StripNumberIndexService sharedStripNumbers;

    @Autowired
    private CacheManager sharedCaches;

    @DynamicPropertySource
    static void devUrl(DynamicPropertyRegistry registry) {
        registry.add("comics.promotion.source-url", StubDevServer::url);
    }

    @BeforeAll
    static void setup() {
        try {
            Path integrationCacheDir = Paths.get("./integration-cache");
            if (Files.exists(integrationCacheDir)) {
                try (Stream<Path> walk = Files.walk(integrationCacheDir)) {
                    walk.sorted(java.util.Comparator.reverseOrder())
                            .map(Path::toFile)
                            .forEach(File::delete);
                }
            }

            log.info("Creating integration cache directory: {}", integrationCacheDir);
            Files.createDirectories(integrationCacheDir);

            // Create comics.json
            String comicsJson = """
                    {
                      "items": {
                        "1": {
                          "id": 1,
                          "name": "Test Comic",
                          "author": "Test Author",
                          "oldest": "2023-01-01",
                          "newest": "2024-05-19",
                          "enabled": true,
                          "description": "A comic for integration testing",
                          "avatarAvailable": true,
                          "source": "gocomics",
                          "sourceIdentifier": "testcomic"
                        },
                        "2": {
                          "id": 2,
                          "name": "Another Test Comic",
                          "author": "Another Test Author",
                          "oldest": "2023-02-15",
                          "newest": "2024-05-18",
                          "enabled": true,
                          "description": "Another comic for integration testing",
                          "avatarAvailable": true,
                          "source": "comicskingdom",
                          "sourceIdentifier": "anothertestcomic"
                        }
                      }
                    }""";
            try {
                Files.writeString(integrationCacheDir.resolve("comics.json"), comicsJson);
            } catch (IOException e) {
                log.error("Failed to write comics.json: {}", e.getMessage(), e);
            }

            // Create empty users.json and preferences.json
            createEmptyJsonFile(integrationCacheDir.resolve("users.json"));
            createEmptyJsonFile(integrationCacheDir.resolve("preferences.json"));
            createEmptyJsonFile(integrationCacheDir.resolve("bootstrap.json"));

            // Create test comic directory and avatar
            Path testComicDir = integrationCacheDir.resolve("TestComic");
            try {
                Files.createDirectories(testComicDir);
                byte[] dummyPng = java.util.Base64.getDecoder().decode(
                        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=");
                Files.write(testComicDir.resolve("avatar.png"), dummyPng);

                // Create test strip files so strip-based queries have data
                Files.createDirectories(testComicDir.resolve("2023"));
                Files.createDirectories(testComicDir.resolve("2024"));
                Files.write(testComicDir.resolve("2023/2023-06-15.png"), dummyPng);
                Files.write(testComicDir.resolve("2023/2023-06-16.png"), dummyPng);
                Files.write(testComicDir.resolve("2023/2023-06-17.png"), dummyPng);
            } catch (IOException e) {
                log.error("Failed to create test comic directory or avatar: {}", e.getMessage(), e);
            }
        } catch (IOException e) {
            log.error("Failed to create integration test directories: {}", e.getMessage(), e);
        }
    }

    private static void createEmptyJsonFile(Path path) throws IOException {
        if (!Files.exists(path)) {
            log.info("Creating empty JSON file: {}", path);
            Files.write(path, "{}".getBytes());
        }
    }

    // The context outlives each class's fixture files, so drop what it remembers about the previous ones
    @BeforeEach
    void resetSharedState() {
        sharedIndex.invalidateCache(TEST_COMIC_ID);
        sharedIndex.invalidateCache(SECOND_COMIC_ID);
        sharedStripNumbers.invalidateCache(TEST_COMIC_ID);
        sharedStripNumbers.invalidateCache(SECOND_COMIC_ID);
        sharedCaches.getCacheNames().forEach(name -> Objects.requireNonNull(sharedCaches.getCache(name)).clear());
        sharedComics.refreshComicList();
    }
}
