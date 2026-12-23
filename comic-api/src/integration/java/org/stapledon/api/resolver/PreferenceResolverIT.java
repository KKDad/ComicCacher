package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.stapledon.AbstractHttpGraphQlIntegrationTest;
import org.stapledon.common.dto.Comic;
import org.stapledon.core.preference.service.PreferenceService;
import org.stapledon.engine.management.ComicRecordService;

import java.time.Clock;
import java.time.LocalDate;

import lombok.extern.slf4j.Slf4j;

/**
 * Integration tests for PreferenceResolver GraphQL operations.
 * Extends AbstractHttpGraphQlIntegrationTest for proper GraphQL testing setup.
 */
@Slf4j
class PreferenceResolverIT extends AbstractHttpGraphQlIntegrationTest {

    @Autowired
    private ComicRecordService comicRecords;

    @Autowired
    private PreferenceService preferences;

    @Autowired private Clock clock;

    // --- GraphQL Queries ---
    private static final String QUERY_PREFERENCES = """
            query {
                preferences {
                    username
                    favoriteComics
                }
            }
            """;

    private static final String MUTATION_ADD_FAVORITE = """
            mutation AddFavorite($comicId: Int!) {
                addFavorite(comicId: $comicId) {
                    preference {
                        username
                        favoriteComics
                    }
                    errors { message }
                }
            }
            """;

    private static final String MUTATION_REMOVE_FAVORITE = """
            mutation RemoveFavorite($comicId: Int!) {
                removeFavorite(comicId: $comicId) {
                    preference {
                        username
                        favoriteComics
                    }
                    errors { message }
                }
            }
            """;

    private static final String MUTATION_UPDATE_LAST_READ = """
            mutation UpdateLastRead($comicId: Int!, $date: Date!) {
                updateLastRead(comicId: $comicId, date: $date) {
                    preference {
                        username
                        lastReadDates {
                            comicId
                            date
                        }
                    }
                    errors { message }
                }
            }
            """;

    // =========================================================================
    // Query Tests
    // =========================================================================

    @Test
    void preferences_withoutAuthentication_returnsUnauthorizedError() {
        getGraphQlTester()
                .document(QUERY_PREFERENCES)
                .execute()
                .errors().satisfy(failedWith("UNAUTHORIZED", "UNAUTHENTICATED"));
    }

    @Test
    void preferences_withAuthentication_returnsPreferences() {
        String jwtToken = authenticateUser();

        getGraphQlTester()
                .mutate()
                .headers(h -> h.setBearerAuth(jwtToken))
                .build()
                .document(QUERY_PREFERENCES)
                .execute()
                .errors().verify()
                .path("preferences.username")
                .entity(String.class)
                .satisfies(username -> assertThat(username).isNotEmpty());
    }

    // =========================================================================
    // Mutation Tests
    // =========================================================================

    @Test
    void addFavorite_withAuthentication_addsComic() {
        String jwtToken = authenticateUser();

        getGraphQlTester()
                .mutate()
                .headers(h -> h.setBearerAuth(jwtToken))
                .build()
                .document(MUTATION_ADD_FAVORITE)
                .variable("comicId", TEST_COMIC_ID)
                .execute()
                .errors().verify()
                .path("addFavorite.preference.favoriteComics")
                .entityList(Integer.class)
                .satisfies(favorites -> assertThat(favorites).contains(TEST_COMIC_ID));
    }

    @Test
    void removeFavorite_withAuthentication_removesComic() {
        String jwtToken = authenticateUser();

        // First add a favorite
        getGraphQlTester()
                .mutate()
                .headers(h -> h.setBearerAuth(jwtToken))
                .build()
                .document(MUTATION_ADD_FAVORITE)
                .variable("comicId", TEST_COMIC_ID)
                .execute()
                .errors().verify();

        // Then remove it
        getGraphQlTester()
                .mutate()
                .headers(h -> h.setBearerAuth(jwtToken))
                .build()
                .document(MUTATION_REMOVE_FAVORITE)
                .variable("comicId", TEST_COMIC_ID)
                .execute()
                .errors().verify()
                .path("removeFavorite.preference.favoriteComics")
                .entityList(Integer.class)
                .satisfies(favorites -> assertThat(favorites).doesNotContain(TEST_COMIC_ID));
    }

    @Test
    void updateLastRead_withAuthentication_updatesDate() {
        String jwtToken = authenticateUser();
        LocalDate today = LocalDate.now(clock);

        getGraphQlTester()
                .mutate()
                .headers(h -> h.setBearerAuth(jwtToken))
                .build()
                .document(MUTATION_UPDATE_LAST_READ)
                .variable("comicId", TEST_COMIC_ID)
                .variable("date", today.toString())
                .execute()
                .errors().verify()
                .path("updateLastRead.preference.lastReadDates")
                .entityList(Object.class)
                .hasSizeGreaterThan(0);
    }

    @Test
    void aComicThatGetsADeletedComicsIdIsNobodysFavorite() {
        Comic deleted = comicRecords.createComic(Comic.builder().name("Short Lived").build()).orElseThrow();
        preferences.addFavorite("fan", deleted.getId());
        comicRecords.deleteComic(deleted.getId());

        Comic next = comicRecords.createComic(Comic.builder().name("Next One").build()).orElseThrow();
        try {
            assertThat(next.getId()).isEqualTo(deleted.getId());
            assertThat(preferences.getPreference("fan").orElseThrow().getFavoriteComics()).doesNotContain(next.getId());
        } finally {
            comicRecords.deleteComic(next.getId());
        }
    }
}
