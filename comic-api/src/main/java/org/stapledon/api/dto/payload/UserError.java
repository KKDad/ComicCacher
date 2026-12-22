package org.stapledon.api.dto.payload;

import org.stapledon.api.dto.ErrorCode;

/**
 * A user-facing error from a mutation.
 */
public record UserError(String message, String field, ErrorCode code) {
}
