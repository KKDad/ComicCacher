package org.stapledon.infrastructure.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.sift.AbstractDiscriminator;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Sifting discriminator for the batch log path MDC value ({@code {jobName}/{fileName}}).
 *
 * <p>Logback 1.6's {@code MDCBasedDiscriminator} rejects any value containing {@code /}, which the per-job log directory needs. This one
 * accepts exactly one {@code /} between a job name and a file name, both from a strict allowlist with no {@code ..}, and returns the
 * default value for anything else, so an MDC value can never point the file appender outside the batch log directory.
 */
public class BatchLogPathDiscriminator extends AbstractDiscriminator<ILoggingEvent> {

    private static final Pattern ALLOWED = Pattern.compile("[A-Za-z0-9_-]{1,100}/[A-Za-z0-9_.-]{1,150}");

    private String key;
    private String defaultValue;

    @Override
    public String getDiscriminatingValue(ILoggingEvent event) {
        Map<String, String> mdc = event.getMDCPropertyMap();
        String value = mdc == null ? null : mdc.get(key);
        if (value == null || !isSafe(value)) {
            return defaultValue;
        }
        return value;
    }

    static boolean isSafe(String value) {
        return ALLOWED.matcher(value).matches() && !value.contains("..");
    }

    @Override
    public void start() {
        boolean errors = false;
        if (key == null || key.isBlank()) {
            addError("The \"Key\" property must be set");
            errors = true;
        }
        if (defaultValue == null || defaultValue.isBlank()) {
            addError("The \"DefaultValue\" property must be set");
            errors = true;
        }
        if (!errors) {
            started = true;
        }
    }

    @Override
    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getDefaultValue() {
        return defaultValue;
    }

    public void setDefaultValue(String defaultValue) {
        this.defaultValue = defaultValue;
    }
}
