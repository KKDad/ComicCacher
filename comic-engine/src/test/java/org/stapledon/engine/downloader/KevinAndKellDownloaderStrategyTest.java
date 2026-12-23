package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import org.jsoup.HttpStatusException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class KevinAndKellDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};

    @Mock
    private InspectorService webInspector;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private UserAgentService userAgentService;

    @Mock
    private SourceThrottleService throttleService;

    private StubbedKevinAndKell strategy;

    @BeforeEach
    void setUp() {
        strategy = new StubbedKevinAndKell(webInspector, imageValidationService, userAgentService, throttleService);
    }

    @ParameterizedTest
    @CsvSource({
        "1995-09-03, https://www.kevinandkell.com/1995/strips/kk19950903.jpg",
        "2012-02-29, https://www.kevinandkell.com/2012/strips/kk20120229.jpg",
        "2026-12-21, https://www.kevinandkell.com/2026/strips/kk20261221.jpg"
    })
    void downloadsTheImageNamedForTheDate(LocalDate date, String url) {
        validImage();

        ComicDownloadResult result = strategy.downloadStrip(request(date));

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getImageData()).isEqualTo(IMAGE);
        assertThat(strategy.imageUrls).containsExactly(url);
    }

    @Test
    void reportsADateWithNoStripAsUnavailable() {
        strategy.missing = true;

        ComicDownloadResult result = strategy.downloadStrip(request(LocalDate.of(1995, 9, 2)));

        assertThat(result.isSuccessful()).isFalse();
        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(result.getHttpStatus()).isEqualTo(404);
    }

    @Test
    void downloadsTheSiteIconAsTheAvatar() {
        validImage();

        assertThat(strategy.downloadAvatar(42, "Kevin and Kell", "kevinandkell")).contains(IMAGE);
        assertThat(strategy.imageUrls).containsExactly("https://www.kevinandkell.com/images/favicon.png");
    }

    private void validImage() {
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.JPEG, 850, 640, IMAGE.length));
    }

    private static ComicDownloadRequest request(LocalDate date) {
        return ComicDownloadRequest.builder()
                .comicId(42)
                .comicName("Kevin and Kell")
                .source("kevinandkell")
                .sourceIdentifier("kevinandkell")
                .date(date)
                .build();
    }

    /** Records image URLs instead of making requests, answering 404 when {@code missing}. */
    private static final class StubbedKevinAndKell extends KevinAndKellDownloaderStrategy {
        private final List<String> imageUrls = new ArrayList<>();
        private boolean missing;

        StubbedKevinAndKell(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService) {
            super(webInspector, imageValidationService, userAgentService, throttleService);
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) throws IOException {
            imageUrls.add(imageUrl);
            if (missing) {
                throw new HttpStatusException("HTTP error fetching image", 404, imageUrl);
            }
            return IMAGE;
        }
    }
}
