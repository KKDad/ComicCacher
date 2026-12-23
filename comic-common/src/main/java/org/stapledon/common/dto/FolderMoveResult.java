package org.stapledon.common.dto;

/**
 * What happened when a renamed comic's folder was to be moved.
 */
public enum FolderMoveResult {
    FAILED,
    MOVED,
    NO_FOLDER,
    TARGET_TAKEN
}
