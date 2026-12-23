import { DocumentTypeDecoration } from '@graphql-typed-document-node/core';
import { useQuery, useInfiniteQuery, useMutation, UseQueryOptions, UseInfiniteQueryOptions, InfiniteData, UseMutationOptions } from '@tanstack/react-query';
import { fetcher } from '../lib/graphql-client';
/** Internal type. DO NOT USE DIRECTLY. */
type Exact<T extends { [key: string]: unknown }> = { [K in keyof T]: T[K] };
/** Internal type. DO NOT USE DIRECTLY. */
export type Incremental<T> = T | { [P in keyof T]?: P extends ' $fragmentName' | '__typename' ? T[P] : never };
/** Input for adding a comic from its source's catalog. */
export type AddComicFromCatalogInput = {
  /** Download new strips. */
  active?: boolean | null | undefined;
  /** Show the comic to readers. */
  enabled?: boolean | null | undefined;
  identifier: string;
  source: string;
};

/** Whether a comic's full archive is fetched, and done. */
export const ArchiveStatus = {
  /** Every strip is stored or given up. It is never fetched again. */
  Complete: 'COMPLETE',
  /** Strips are left to fetch. */
  InProgress: 'IN_PROGRESS',
  /** Not wanted. */
  Off: 'OFF'
} as const;

export type ArchiveStatus = typeof ArchiveStatus[keyof typeof ArchiveStatus];
/** Data types for batch job parameters. */
export const BatchJobParameterType = {
  Boolean: 'BOOLEAN',
  Enum: 'ENUM',
  Integer: 'INTEGER',
  String: 'STRING'
} as const;

export type BatchJobParameterType = typeof BatchJobParameterType[keyof typeof BatchJobParameterType];
/** Possible batch job status values. */
export const BatchStatusEnum = {
  Abandoned: 'ABANDONED',
  Completed: 'COMPLETED',
  Failed: 'FAILED',
  Started: 'STARTED',
  Starting: 'STARTING',
  Stopped: 'STOPPED',
  Stopping: 'STOPPING',
  Unknown: 'UNKNOWN'
} as const;

export type BatchStatusEnum = typeof BatchStatusEnum[keyof typeof BatchStatusEnum];
/** Days of the week. */
export const DayOfWeek = {
  Friday: 'FRIDAY',
  Monday: 'MONDAY',
  Saturday: 'SATURDAY',
  Sunday: 'SUNDAY',
  Thursday: 'THURSDAY',
  Tuesday: 'TUESDAY',
  Wednesday: 'WEDNESDAY'
} as const;

export type DayOfWeek = typeof DayOfWeek[keyof typeof DayOfWeek];
/** The final result for a comic on a day, judged by the files on disk first. */
export const DayOutcome = {
  /** A strip was expected and isn't on disk. */
  Missing: 'MISSING',
  /** No strip was expected: not a publication day, before the first strip, an inactive comic, or a numbered source with no failure. */
  OffDay: 'OFF_DAY',
  /** The strip is on disk. */
  OnDisk: 'ON_DISK',
  /** Today, and the daily run hasn't finished yet. */
  Pending: 'PENDING'
} as const;

export type DayOutcome = typeof DayOutcome[keyof typeof DayOutcome];
/**
 * Standard error codes returned by the API.
 * These codes appear in error responses to help clients handle errors programmatically.
 */
export const ErrorCode = {
  /** Comic with the specified ID does not exist. */
  ComicNotFound: 'COMIC_NOT_FOUND',
  /** User does not have permission for this operation. */
  Forbidden: 'FORBIDDEN',
  /** Internal server error. */
  InternalError: 'INTERNAL_ERROR',
  /** Invalid credentials provided. */
  InvalidCredentials: 'INVALID_CREDENTIALS',
  /** Password does not meet requirements. */
  InvalidPassword: 'INVALID_PASSWORD',
  /** Token is invalid or malformed. */
  InvalidToken: 'INVALID_TOKEN',
  /** Requested resource was not found. */
  NotFound: 'NOT_FOUND',
  /** Rate limit exceeded. */
  RateLimited: 'RATE_LIMITED',
  /** Comic strip not available for the requested date. */
  StripNotFound: 'STRIP_NOT_FOUND',
  /** Token has expired. */
  TokenExpired: 'TOKEN_EXPIRED',
  /** Authentication required but not provided. */
  Unauthenticated: 'UNAUTHENTICATED',
  /** Username or email already exists. */
  UserAlreadyExists: 'USER_ALREADY_EXISTS',
  /** User account not found. */
  UserNotFound: 'USER_NOT_FOUND',
  /** Input validation failed. */
  ValidationError: 'VALIDATION_ERROR'
} as const;

export type ErrorCode = typeof ErrorCode[keyof typeof ErrorCode];
/** Input for user login. */
export type LoginInput = {
  /** User's password. */
  password: string;
  /** Username or email address. */
  username: string;
};

/** Input for new user registration. */
export type RegisterInput = {
  /** User's display name. */
  displayName?: string | null | undefined;
  /** User's email address. */
  email: string;
  /** User's password. */
  password: string;
  /** Desired username (must be unique). */
  username: string;
};

/**
 * Possible retrieval status values.
 * Mirrors the Java ComicRetrievalStatus enum 1:1.
 */
export const RetrievalStatusEnum = {
  AuthenticationError: 'AUTHENTICATION_ERROR',
  ComicUnavailable: 'COMIC_UNAVAILABLE',
  NetworkError: 'NETWORK_ERROR',
  ParsingError: 'PARSING_ERROR',
  RateLimited: 'RATE_LIMITED',
  StorageError: 'STORAGE_ERROR',
  Success: 'SUCCESS',
  UnknownError: 'UNKNOWN_ERROR'
} as const;

export type RetrievalStatusEnum = typeof RetrievalStatusEnum[keyof typeof RetrievalStatusEnum];
/** How a source identifies strips. */
export const SourceKind = {
  /** Strips by date. */
  Daily: 'DAILY',
  /** Numbered strips. */
  Indexed: 'INDEXED'
} as const;

export type SourceKind = typeof SourceKind[keyof typeof SourceKind];
/** Where a comic's start value came from. */
export const StartSource = {
  /** Read from the source, or proven by a stored strip. */
  Detected: 'DETECTED',
  /** Set by an admin. Detection never overwrites it. */
  Manual: 'MANUAL'
} as const;

export type StartSource = typeof StartSource[keyof typeof StartSource];
/**
 * Input for updating an existing comic.
 * All fields are optional - only provided fields will be updated.
 */
export type UpdateComicInput = {
  /** Whether new strips are downloaded. */
  active?: boolean | null | undefined;
  /** Author/creator of the comic. */
  author?: string | null | undefined;
  /** Description of the comic. */
  description?: string | null | undefined;
  /** Whether this comic is enabled for display. */
  enabled?: boolean | null | undefined;
  /** Lowest strip number, for numbered (indexed) comics such as Freefall. */
  firstStripNumber?: number | null | undefined;
  /** Highest downloaded strip number, for numbered (indexed) comics. */
  lastStripNumber?: number | null | undefined;
  /** Display name of the comic. */
  name?: string | null | undefined;
  /** Days of the week when this comic publishes. */
  publicationDays?: Array<DayOfWeek> | null | undefined;
  /** Source provider for this comic. */
  source?: string | null | undefined;
  /** Identifier used by the source. */
  sourceIdentifier?: string | null | undefined;
  /** First strip date the source has, for daily comics. Backfill never scans before it. */
  sourceStartDate?: string | null | undefined;
};

export type GetApiBuildInfoQueryVariables = Exact<{ [key: string]: never; }>;


export type GetApiBuildInfoQuery = { health: { buildInfo: { version: string | null, buildTime: string | null, gitCommit: string | null, gitBranch: string | null } | null } };

export type LoginMutationVariables = Exact<{
  input: LoginInput;
}>;


export type LoginMutation = { login: { token: string, refreshToken: string, username: string, displayName: string | null } };

export type RegisterMutationVariables = Exact<{
  input: RegisterInput;
}>;


export type RegisterMutation = { register: { token: string, refreshToken: string, username: string, displayName: string | null } };

export type RefreshTokenMutationVariables = Exact<{
  refreshToken: string;
}>;


export type RefreshTokenMutation = { refreshToken: { token: string, refreshToken: string, username: string, displayName: string | null } };

export type ForgotPasswordMutationVariables = Exact<{
  email: string;
}>;


export type ForgotPasswordMutation = { forgotPassword: boolean };

export type ResetPasswordMutationVariables = Exact<{
  token: string;
  newPassword: string;
}>;


export type ResetPasswordMutation = { resetPassword: { token: string, refreshToken: string, username: string, displayName: string | null } };

export type LogoutMutationVariables = Exact<{ [key: string]: never; }>;


export type LogoutMutation = { logout: boolean };

export type GetCurrentUserQueryVariables = Exact<{ [key: string]: never; }>;


export type GetCurrentUserQuery = { me: { username: string, email: string | null, displayName: string | null, created: string | null, lastLogin: string | null, roles: Array<string> } | null };

export type GetBatchSchedulersQueryVariables = Exact<{ [key: string]: never; }>;


export type GetBatchSchedulersQuery = { batchSchedulers: Array<{ jobName: string, cronExpression: string, description: string | null, timezone: string, nextRunTime: string | null, paused: boolean, availableParameters: Array<{ name: string, label: string, type: BatchJobParameterType, defaultValue: string | null, options: Array<{ value: string, label: string }> | null }> }> };

export type GetRecentBatchJobsQueryVariables = Exact<{
  count?: number | null | undefined;
}>;


export type GetRecentBatchJobsQuery = { recentBatchJobs: Array<{ executionId: number, jobName: string, status: BatchStatusEnum, startTime: string, durationMs: number | null, exitDescription: string | null }> };

export type GetBatchJobLogQueryVariables = Exact<{
  executionId: number;
  jobName: string;
}>;


export type GetBatchJobLogQuery = { batchJobLog: string | null };

export type TriggerJobMutationVariables = Exact<{
  jobName: string;
  parameters?: any;
}>;


export type TriggerJobMutation = { triggerJob: { batchJob: { executionId: number, jobName: string, status: BatchStatusEnum, startTime: string } | null, errors: Array<{ message: string, field: string | null, code: ErrorCode | null }> } };

export type ToggleJobSchedulerMutationVariables = Exact<{
  jobName: string;
  paused: boolean;
}>;


export type ToggleJobSchedulerMutation = { toggleJobScheduler: { scheduler: { jobName: string, paused: boolean, lastToggled: string | null, toggledBy: string | null } | null, errors: Array<{ message: string, field: string | null, code: ErrorCode | null }> } };

export type GetUserPreferencesQueryVariables = Exact<{ [key: string]: never; }>;


export type GetUserPreferencesQuery = { preferences: { favoriteComics: Array<number>, displaySettings: any, lastReadDates: Array<{ comicId: number, date: string }> } | null };

export type GetComicsQueryVariables = Exact<{
  first?: number | null | undefined;
  after?: string | null | undefined;
}>;


export type GetComicsQuery = { comics: { edges: Array<{ node: { id: number, name: string, newest: string | null, avatarUrl: string | null, lastStrip: { imageUrl: string | null, date: string } | null } }>, pageInfo: { hasNextPage: boolean, endCursor: string | null } } };

export type GetComicQueryVariables = Exact<{
  id: number;
}>;


export type GetComicQuery = { comic: { id: number, name: string, description: string | null, author: string | null, source: string | null, oldest: string | null, newest: string | null, avatarUrl: string | null, lastStrip: { imageUrl: string | null, date: string, width: number | null, height: number | null } | null } | null };

export type SearchComicsQueryVariables = Exact<{
  query: string;
}>;


export type SearchComicsQuery = { search: { comics: Array<{ id: number, name: string, newest: string | null, avatarUrl: string | null, lastStrip: { imageUrl: string | null, date: string } | null }> } };

export type AddFavoriteMutationVariables = Exact<{
  comicId: number;
}>;


export type AddFavoriteMutation = { addFavorite: { preference: { favoriteComics: Array<number> } | null, errors: Array<{ message: string, field: string | null, code: ErrorCode | null }> } };

export type RemoveFavoriteMutationVariables = Exact<{
  comicId: number;
}>;


export type RemoveFavoriteMutation = { removeFavorite: { preference: { favoriteComics: Array<number> } | null, errors: Array<{ message: string, field: string | null, code: ErrorCode | null }> } };

export type UpdateLastReadMutationVariables = Exact<{
  comicId: number;
  date: string;
}>;


export type UpdateLastReadMutation = { updateLastRead: { preference: { lastReadDates: Array<{ comicId: number, date: string }> } | null, errors: Array<{ message: string, field: string | null, code: ErrorCode | null }> } };

export type UpdateDisplaySettingsMutationVariables = Exact<{
  settings: any;
}>;


export type UpdateDisplaySettingsMutation = { updateDisplaySettings: { preference: { displaySettings: any } | null, errors: Array<{ message: string, field: string | null, code: ErrorCode | null }> } };

export type GetStripWindowQueryVariables = Exact<{
  comicId: number;
  center: string;
  before: number;
  after: number;
}>;


export type GetStripWindowQuery = { comic: { id: number, name: string, oldest: string | null, newest: string | null, avatarUrl: string | null, stripWindow: Array<{ date: string, available: boolean, imageUrl: string | null, width: number | null, height: number | null, transcript: string | null, altText: string | null, images: Array<{ url: string, width: number | null, height: number | null, altText: string | null }> }> } | null };

export type GetRandomStripQueryVariables = Exact<{
  comicId?: number | null | undefined;
}>;


export type GetRandomStripQuery = { randomStrip: { date: string } | null };

export type GetStripAvailabilityQueryVariables = Exact<{
  comicId: number;
  early: Array<string> | string;
  late: Array<string> | string;
}>;


export type GetStripAvailabilityQuery = { comic: { id: number, early: Array<{ date: string, available: boolean }>, late: Array<{ date: string, available: boolean }> } | null };

export type GetComicsForDateQueryVariables = Exact<{
  first?: number | null | undefined;
  after?: string | null | undefined;
  date: string;
}>;


export type GetComicsForDateQuery = { comics: { pageInfo: { hasNextPage: boolean, endCursor: string | null }, edges: Array<{ node: { id: number, name: string, avatarUrl: string | null, oldest: string | null, newest: string | null, strip: { date: string, available: boolean, imageUrl: string | null, width: number | null, height: number | null, transcript: string | null, altText: string | null, images: Array<{ url: string, width: number | null, height: number | null, altText: string | null }> } | null } }> } };

export type GetCombinedMetricsQueryVariables = Exact<{ [key: string]: never; }>;


export type GetCombinedMetricsQuery = { combinedMetrics: { lastUpdated: string | null, storage: { totalBytes: number | null, comicCount: number | null, comics: Array<{ comicId: number | null, source: string | null, comicName: string, totalBytes: number, imageCount: number }> | null } | null, access: { totalAccesses: number | null, comics: Array<{ comicId: number | null, source: string | null, comicName: string, accessCount: number, averageAccessTimeMs: number | null, lastAccessed: string | null }> | null } | null } | null };

export type RetrievalRecordFieldsFragment = { id: string, comicDate: string | null, stripNumber: number | null, status: RetrievalStatusEnum, errorMessage: string | null, httpStatusCode: number | null, retrievalDurationMs: number | null, imageSize: number | null, attemptedAt: string | null, attempts: number | null, firstFailure: { status: RetrievalStatusEnum, attemptedAt: string | null } | null };

export type GetRetrievalHealthQueryVariables = Exact<{
  days?: number | null | undefined;
  errorLimit?: number | null | undefined;
}>;


export type GetRetrievalHealthQuery = { retrievalHealth: { targetDate: string, lastRun: { executionId: number, jobName: string, status: BatchStatusEnum, startTime: string, durationMs: number | null } | null, sources: Array<{ source: string, success: number, unavailable: number, rateLimited: number, failed: number }>, todaysErrors: Array<{ recovered: boolean, record: { comicId: number | null, comicName: string, source: string | null, id: string, comicDate: string | null, stripNumber: number | null, status: RetrievalStatusEnum, errorMessage: string | null, httpStatusCode: number | null, retrievalDurationMs: number | null, imageSize: number | null, attemptedAt: string | null, attempts: number | null, firstFailure: { status: RetrievalStatusEnum, attemptedAt: string | null } | null } }>, comics: Array<{ comicId: number, comicName: string, source: string | null, enabled: boolean, active: boolean, indexed: boolean, publicationDays: Array<DayOfWeek> | null, newest: string | null, expectedLatest: string | null, stale: boolean, noNewStrips: boolean, missingStreak: number, latestError: { id: string, comicDate: string | null, stripNumber: number | null, status: RetrievalStatusEnum, errorMessage: string | null, httpStatusCode: number | null, retrievalDurationMs: number | null, imageSize: number | null, attemptedAt: string | null, attempts: number | null, firstFailure: { status: RetrievalStatusEnum, attemptedAt: string | null } | null } | null, days: Array<{ date: string, outcome: DayOutcome, recovered: boolean, retryPending: boolean, record: { id: string, comicDate: string | null, stripNumber: number | null, status: RetrievalStatusEnum, errorMessage: string | null, httpStatusCode: number | null, retrievalDurationMs: number | null, imageSize: number | null, attemptedAt: string | null, attempts: number | null, firstFailure: { status: RetrievalStatusEnum, attemptedAt: string | null } | null } | null }> }> } };

export type RetryComicRetrievalMutationVariables = Exact<{
  comicId: number;
  date: string;
}>;


export type RetryComicRetrievalMutation = { retryComicRetrieval: { queued: boolean, errors: Array<{ message: string }> } };

export type SourceComicFieldsFragment = { id: number, name: string, sourceIdentifier: string | null, enabled: boolean | null, active: boolean | null, avatarUrl: string | null, avatarAvailable: boolean | null, avatarPending: boolean, oldest: string | null, firstStripNumber: number | null, sourceStartDate: string | null, startSource: StartSource | null, startPending: boolean, reportedStartDate: string | null, reportedStartStripNumber: number | null, archive: { status: ArchiveStatus, copiedFromDev: boolean, completedAt: string | null, stripsLeft: number | null, stripsGivenUp: number } | null };

export type GetSourcesQueryVariables = Exact<{ [key: string]: never; }>;


export type GetSourcesQuery = { sources: Array<{ id: string, displayName: string, kind: SourceKind, hasCatalog: boolean, catalogCount: number, configuredCount: number, activeCount: number, lastRefreshed: string | null, lastRefreshError: string | null, refreshing: boolean, fullArchives: Array<{ id: number, archive: { status: ArchiveStatus, copiedFromDev: boolean, stripsLeft: number | null, stripsGivenUp: number } | null }>, settings: { userAgent: string | null, throttleMinDelayMs: number, throttleMaxDelayMs: number, retryMaxAttempts: number, retryInitialBackoffMs: number, retryMaxBackoffMs: number, backfillEnabled: boolean, backfillMaxDaysBack: number, backfillMaxPerRun: number, backfillMaxPerDay: number, backfillRecentDays: number, backfillPreferColor: boolean } }> };

export type GetSourceCatalogQueryVariables = Exact<{
  id: string;
  first?: number | null | undefined;
  after?: string | null | undefined;
}>;


export type GetSourceCatalogQuery = { source: { id: string, displayName: string, kind: SourceKind, hasCatalog: boolean, canDetectStart: boolean, catalogCount: number, configuredCount: number, activeCount: number, lastRefreshed: string | null, lastRefreshError: string | null, refreshing: boolean, catalog: { pageInfo: { hasNextPage: boolean, endCursor: string | null }, edges: Array<{ node: { identifier: string, name: string, author: string | null, description: string | null, tags: Array<string>, pageUrl: string, thumbnailUrl: string | null, thumbnailPending: boolean, startDate: string | null, startStripNumber: number | null, removedAt: string | null, comic: { id: number, name: string, sourceIdentifier: string | null, enabled: boolean | null, active: boolean | null, avatarUrl: string | null, avatarAvailable: boolean | null, avatarPending: boolean, oldest: string | null, firstStripNumber: number | null, sourceStartDate: string | null, startSource: StartSource | null, startPending: boolean, reportedStartDate: string | null, reportedStartStripNumber: number | null, archive: { status: ArchiveStatus, copiedFromDev: boolean, completedAt: string | null, stripsLeft: number | null, stripsGivenUp: number } | null } | null } }> }, orphans: Array<{ id: number, name: string, sourceIdentifier: string | null, enabled: boolean | null, active: boolean | null, avatarUrl: string | null, avatarAvailable: boolean | null, avatarPending: boolean, oldest: string | null, firstStripNumber: number | null, sourceStartDate: string | null, startSource: StartSource | null, startPending: boolean, reportedStartDate: string | null, reportedStartStripNumber: number | null, archive: { status: ArchiveStatus, copiedFromDev: boolean, completedAt: string | null, stripsLeft: number | null, stripsGivenUp: number } | null }> } | null };

export type RefreshSourceCatalogMutationVariables = Exact<{
  source: string;
}>;


export type RefreshSourceCatalogMutation = { refreshSourceCatalog: { batchJob: { executionId: number, status: BatchStatusEnum } | null, errors: Array<{ message: string, field: string | null }> } };

export type AddComicFromCatalogMutationVariables = Exact<{
  input: AddComicFromCatalogInput;
}>;


export type AddComicFromCatalogMutation = { addComicFromCatalog: { comic: { id: number, name: string, sourceIdentifier: string | null, enabled: boolean | null, active: boolean | null, avatarUrl: string | null, avatarAvailable: boolean | null, avatarPending: boolean, oldest: string | null, firstStripNumber: number | null, sourceStartDate: string | null, startSource: StartSource | null, startPending: boolean, reportedStartDate: string | null, reportedStartStripNumber: number | null, archive: { status: ArchiveStatus, copiedFromDev: boolean, completedAt: string | null, stripsLeft: number | null, stripsGivenUp: number } | null } | null, errors: Array<{ message: string, field: string | null, code: ErrorCode | null }> } };

export type UpdateSourceComicMutationVariables = Exact<{
  id: number;
  input: UpdateComicInput;
}>;


export type UpdateSourceComicMutation = { updateComic: { comic: { id: number, name: string, sourceIdentifier: string | null, enabled: boolean | null, active: boolean | null, avatarUrl: string | null, avatarAvailable: boolean | null, avatarPending: boolean, oldest: string | null, firstStripNumber: number | null, sourceStartDate: string | null, startSource: StartSource | null, startPending: boolean, reportedStartDate: string | null, reportedStartStripNumber: number | null, archive: { status: ArchiveStatus, copiedFromDev: boolean, completedAt: string | null, stripsLeft: number | null, stripsGivenUp: number } | null } | null, errors: Array<{ message: string, field: string | null, code: ErrorCode | null }> } };

export type FetchComicAvatarMutationVariables = Exact<{
  id: number;
}>;


export type FetchComicAvatarMutation = { fetchComicAvatar: { queued: boolean, errors: Array<{ message: string }> } };

export type DetectComicStartMutationVariables = Exact<{
  id: number;
}>;


export type DetectComicStartMutation = { detectComicStart: { queued: boolean, errors: Array<{ message: string }> } };

export type SetComicFullArchiveMutationVariables = Exact<{
  comicId: number;
  enabled: boolean;
}>;


export type SetComicFullArchiveMutation = { setComicFullArchive: { comic: { id: number, name: string, sourceIdentifier: string | null, enabled: boolean | null, active: boolean | null, avatarUrl: string | null, avatarAvailable: boolean | null, avatarPending: boolean, oldest: string | null, firstStripNumber: number | null, sourceStartDate: string | null, startSource: StartSource | null, startPending: boolean, reportedStartDate: string | null, reportedStartStripNumber: number | null, archive: { status: ArchiveStatus, copiedFromDev: boolean, completedAt: string | null, stripsLeft: number | null, stripsGivenUp: number } | null } | null, errors: Array<{ message: string }> } };

export type RetryGivenUpStripsMutationVariables = Exact<{
  comicId: number;
}>;


export type RetryGivenUpStripsMutation = { retryGivenUpStrips: { strips: number, errors: Array<{ message: string }> } };

export type RequestCatalogThumbnailsMutationVariables = Exact<{
  source: string;
  identifiers: Array<string> | string;
}>;


export type RequestCatalogThumbnailsMutation = { requestCatalogThumbnails: { queued: number } };


export class TypedDocumentString<TResult, TVariables>
  extends String
  implements DocumentTypeDecoration<TResult, TVariables>
{
  __apiType?: NonNullable<DocumentTypeDecoration<TResult, TVariables>['__apiType']>;
  private value: string;
  public __meta__?: Record<string, any> | undefined;

  constructor(value: string, __meta__?: Record<string, any> | undefined) {
    super(value);
    this.value = value;
    this.__meta__ = __meta__;
  }

  override toString(): string & DocumentTypeDecoration<TResult, TVariables> {
    return this.value;
  }
}
export const RetrievalRecordFieldsFragmentDoc = new TypedDocumentString(`
    fragment RetrievalRecordFields on RetrievalRecord {
  id
  comicDate
  stripNumber
  status
  errorMessage
  httpStatusCode
  retrievalDurationMs
  imageSize
  attemptedAt
  attempts
  firstFailure {
    status
    attemptedAt
  }
}
    `, {"fragmentName":"RetrievalRecordFields"});
export const SourceComicFieldsFragmentDoc = new TypedDocumentString(`
    fragment SourceComicFields on Comic {
  id
  name
  sourceIdentifier
  enabled
  active
  avatarUrl
  avatarAvailable
  avatarPending
  oldest
  firstStripNumber
  sourceStartDate
  startSource
  startPending
  reportedStartDate
  reportedStartStripNumber
  archive {
    status
    copiedFromDev
    completedAt
    stripsLeft
    stripsGivenUp
  }
}
    `, {"fragmentName":"SourceComicFields"});
export const GetApiBuildInfoDocument = new TypedDocumentString(`
    query GetApiBuildInfo {
  health {
    buildInfo {
      version
      buildTime
      gitCommit
      gitBranch
    }
  }
}
    `);

export const useGetApiBuildInfoQuery = <
      TData = GetApiBuildInfoQuery,
      TError = unknown
    >(
      variables?: GetApiBuildInfoQueryVariables,
      options?: Omit<UseQueryOptions<GetApiBuildInfoQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetApiBuildInfoQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetApiBuildInfoQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetApiBuildInfo'] : ['GetApiBuildInfo', variables],
    queryFn: fetcher<GetApiBuildInfoQuery, GetApiBuildInfoQueryVariables>(GetApiBuildInfoDocument, variables),
    ...options
  }
    )};

useGetApiBuildInfoQuery.getKey = (variables?: GetApiBuildInfoQueryVariables) => variables === undefined ? ['GetApiBuildInfo'] : ['GetApiBuildInfo', variables];

export const useInfiniteGetApiBuildInfoQuery = <
      TData = InfiniteData<GetApiBuildInfoQuery>,
      TError = unknown
    >(
      variables: GetApiBuildInfoQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetApiBuildInfoQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetApiBuildInfoQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetApiBuildInfoQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetApiBuildInfo.infinite'] : ['GetApiBuildInfo.infinite', variables],
      queryFn: (metaData) => fetcher<GetApiBuildInfoQuery, GetApiBuildInfoQueryVariables>(GetApiBuildInfoDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetApiBuildInfoQuery.getKey = (variables?: GetApiBuildInfoQueryVariables) => variables === undefined ? ['GetApiBuildInfo.infinite'] : ['GetApiBuildInfo.infinite', variables];


useGetApiBuildInfoQuery.fetcher = (variables?: GetApiBuildInfoQueryVariables, options?: RequestInit['headers']) => fetcher<GetApiBuildInfoQuery, GetApiBuildInfoQueryVariables>(GetApiBuildInfoDocument, variables, options);

export const LoginDocument = new TypedDocumentString(`
    mutation Login($input: LoginInput!) {
  login(input: $input) {
    token
    refreshToken
    username
    displayName
  }
}
    `);

export const useLoginMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<LoginMutation, TError, LoginMutationVariables, TContext>) => {
    
    return useMutation<LoginMutation, TError, LoginMutationVariables, TContext>(
      {
    mutationKey: ['Login'],
    mutationFn: (variables?: LoginMutationVariables) => fetcher<LoginMutation, LoginMutationVariables>(LoginDocument, variables)(),
    ...options
  }
    )};


useLoginMutation.fetcher = (variables: LoginMutationVariables, options?: RequestInit['headers']) => fetcher<LoginMutation, LoginMutationVariables>(LoginDocument, variables, options);

export const RegisterDocument = new TypedDocumentString(`
    mutation Register($input: RegisterInput!) {
  register(input: $input) {
    token
    refreshToken
    username
    displayName
  }
}
    `);

export const useRegisterMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<RegisterMutation, TError, RegisterMutationVariables, TContext>) => {
    
    return useMutation<RegisterMutation, TError, RegisterMutationVariables, TContext>(
      {
    mutationKey: ['Register'],
    mutationFn: (variables?: RegisterMutationVariables) => fetcher<RegisterMutation, RegisterMutationVariables>(RegisterDocument, variables)(),
    ...options
  }
    )};


useRegisterMutation.fetcher = (variables: RegisterMutationVariables, options?: RequestInit['headers']) => fetcher<RegisterMutation, RegisterMutationVariables>(RegisterDocument, variables, options);

export const RefreshTokenDocument = new TypedDocumentString(`
    mutation RefreshToken($refreshToken: String!) {
  refreshToken(refreshToken: $refreshToken) {
    token
    refreshToken
    username
    displayName
  }
}
    `);

export const useRefreshTokenMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<RefreshTokenMutation, TError, RefreshTokenMutationVariables, TContext>) => {
    
    return useMutation<RefreshTokenMutation, TError, RefreshTokenMutationVariables, TContext>(
      {
    mutationKey: ['RefreshToken'],
    mutationFn: (variables?: RefreshTokenMutationVariables) => fetcher<RefreshTokenMutation, RefreshTokenMutationVariables>(RefreshTokenDocument, variables)(),
    ...options
  }
    )};


useRefreshTokenMutation.fetcher = (variables: RefreshTokenMutationVariables, options?: RequestInit['headers']) => fetcher<RefreshTokenMutation, RefreshTokenMutationVariables>(RefreshTokenDocument, variables, options);

export const ForgotPasswordDocument = new TypedDocumentString(`
    mutation ForgotPassword($email: String!) {
  forgotPassword(email: $email)
}
    `);

export const useForgotPasswordMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<ForgotPasswordMutation, TError, ForgotPasswordMutationVariables, TContext>) => {
    
    return useMutation<ForgotPasswordMutation, TError, ForgotPasswordMutationVariables, TContext>(
      {
    mutationKey: ['ForgotPassword'],
    mutationFn: (variables?: ForgotPasswordMutationVariables) => fetcher<ForgotPasswordMutation, ForgotPasswordMutationVariables>(ForgotPasswordDocument, variables)(),
    ...options
  }
    )};


useForgotPasswordMutation.fetcher = (variables: ForgotPasswordMutationVariables, options?: RequestInit['headers']) => fetcher<ForgotPasswordMutation, ForgotPasswordMutationVariables>(ForgotPasswordDocument, variables, options);

export const ResetPasswordDocument = new TypedDocumentString(`
    mutation ResetPassword($token: String!, $newPassword: String!) {
  resetPassword(token: $token, newPassword: $newPassword) {
    token
    refreshToken
    username
    displayName
  }
}
    `);

export const useResetPasswordMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<ResetPasswordMutation, TError, ResetPasswordMutationVariables, TContext>) => {
    
    return useMutation<ResetPasswordMutation, TError, ResetPasswordMutationVariables, TContext>(
      {
    mutationKey: ['ResetPassword'],
    mutationFn: (variables?: ResetPasswordMutationVariables) => fetcher<ResetPasswordMutation, ResetPasswordMutationVariables>(ResetPasswordDocument, variables)(),
    ...options
  }
    )};


useResetPasswordMutation.fetcher = (variables: ResetPasswordMutationVariables, options?: RequestInit['headers']) => fetcher<ResetPasswordMutation, ResetPasswordMutationVariables>(ResetPasswordDocument, variables, options);

export const LogoutDocument = new TypedDocumentString(`
    mutation Logout {
  logout
}
    `);

export const useLogoutMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<LogoutMutation, TError, LogoutMutationVariables, TContext>) => {
    
    return useMutation<LogoutMutation, TError, LogoutMutationVariables, TContext>(
      {
    mutationKey: ['Logout'],
    mutationFn: (variables?: LogoutMutationVariables) => fetcher<LogoutMutation, LogoutMutationVariables>(LogoutDocument, variables)(),
    ...options
  }
    )};


useLogoutMutation.fetcher = (variables?: LogoutMutationVariables, options?: RequestInit['headers']) => fetcher<LogoutMutation, LogoutMutationVariables>(LogoutDocument, variables, options);

export const GetCurrentUserDocument = new TypedDocumentString(`
    query GetCurrentUser {
  me {
    username
    email
    displayName
    created
    lastLogin
    roles
  }
}
    `);

export const useGetCurrentUserQuery = <
      TData = GetCurrentUserQuery,
      TError = unknown
    >(
      variables?: GetCurrentUserQueryVariables,
      options?: Omit<UseQueryOptions<GetCurrentUserQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetCurrentUserQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetCurrentUserQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetCurrentUser'] : ['GetCurrentUser', variables],
    queryFn: fetcher<GetCurrentUserQuery, GetCurrentUserQueryVariables>(GetCurrentUserDocument, variables),
    ...options
  }
    )};

useGetCurrentUserQuery.getKey = (variables?: GetCurrentUserQueryVariables) => variables === undefined ? ['GetCurrentUser'] : ['GetCurrentUser', variables];

export const useInfiniteGetCurrentUserQuery = <
      TData = InfiniteData<GetCurrentUserQuery>,
      TError = unknown
    >(
      variables: GetCurrentUserQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetCurrentUserQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetCurrentUserQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetCurrentUserQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetCurrentUser.infinite'] : ['GetCurrentUser.infinite', variables],
      queryFn: (metaData) => fetcher<GetCurrentUserQuery, GetCurrentUserQueryVariables>(GetCurrentUserDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetCurrentUserQuery.getKey = (variables?: GetCurrentUserQueryVariables) => variables === undefined ? ['GetCurrentUser.infinite'] : ['GetCurrentUser.infinite', variables];


useGetCurrentUserQuery.fetcher = (variables?: GetCurrentUserQueryVariables, options?: RequestInit['headers']) => fetcher<GetCurrentUserQuery, GetCurrentUserQueryVariables>(GetCurrentUserDocument, variables, options);

export const GetBatchSchedulersDocument = new TypedDocumentString(`
    query GetBatchSchedulers {
  batchSchedulers {
    jobName
    cronExpression
    description
    timezone
    nextRunTime
    paused
    availableParameters {
      name
      label
      type
      defaultValue
      options {
        value
        label
      }
    }
  }
}
    `);

export const useGetBatchSchedulersQuery = <
      TData = GetBatchSchedulersQuery,
      TError = unknown
    >(
      variables?: GetBatchSchedulersQueryVariables,
      options?: Omit<UseQueryOptions<GetBatchSchedulersQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetBatchSchedulersQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetBatchSchedulersQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetBatchSchedulers'] : ['GetBatchSchedulers', variables],
    queryFn: fetcher<GetBatchSchedulersQuery, GetBatchSchedulersQueryVariables>(GetBatchSchedulersDocument, variables),
    ...options
  }
    )};

useGetBatchSchedulersQuery.getKey = (variables?: GetBatchSchedulersQueryVariables) => variables === undefined ? ['GetBatchSchedulers'] : ['GetBatchSchedulers', variables];

export const useInfiniteGetBatchSchedulersQuery = <
      TData = InfiniteData<GetBatchSchedulersQuery>,
      TError = unknown
    >(
      variables: GetBatchSchedulersQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetBatchSchedulersQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetBatchSchedulersQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetBatchSchedulersQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetBatchSchedulers.infinite'] : ['GetBatchSchedulers.infinite', variables],
      queryFn: (metaData) => fetcher<GetBatchSchedulersQuery, GetBatchSchedulersQueryVariables>(GetBatchSchedulersDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetBatchSchedulersQuery.getKey = (variables?: GetBatchSchedulersQueryVariables) => variables === undefined ? ['GetBatchSchedulers.infinite'] : ['GetBatchSchedulers.infinite', variables];


useGetBatchSchedulersQuery.fetcher = (variables?: GetBatchSchedulersQueryVariables, options?: RequestInit['headers']) => fetcher<GetBatchSchedulersQuery, GetBatchSchedulersQueryVariables>(GetBatchSchedulersDocument, variables, options);

export const GetRecentBatchJobsDocument = new TypedDocumentString(`
    query GetRecentBatchJobs($count: Int = 10) {
  recentBatchJobs(count: $count) {
    executionId
    jobName
    status
    startTime
    durationMs
    exitDescription
  }
}
    `);

export const useGetRecentBatchJobsQuery = <
      TData = GetRecentBatchJobsQuery,
      TError = unknown
    >(
      variables?: GetRecentBatchJobsQueryVariables,
      options?: Omit<UseQueryOptions<GetRecentBatchJobsQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetRecentBatchJobsQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetRecentBatchJobsQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetRecentBatchJobs'] : ['GetRecentBatchJobs', variables],
    queryFn: fetcher<GetRecentBatchJobsQuery, GetRecentBatchJobsQueryVariables>(GetRecentBatchJobsDocument, variables),
    ...options
  }
    )};

useGetRecentBatchJobsQuery.getKey = (variables?: GetRecentBatchJobsQueryVariables) => variables === undefined ? ['GetRecentBatchJobs'] : ['GetRecentBatchJobs', variables];

export const useInfiniteGetRecentBatchJobsQuery = <
      TData = InfiniteData<GetRecentBatchJobsQuery>,
      TError = unknown
    >(
      variables: GetRecentBatchJobsQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetRecentBatchJobsQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetRecentBatchJobsQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetRecentBatchJobsQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetRecentBatchJobs.infinite'] : ['GetRecentBatchJobs.infinite', variables],
      queryFn: (metaData) => fetcher<GetRecentBatchJobsQuery, GetRecentBatchJobsQueryVariables>(GetRecentBatchJobsDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetRecentBatchJobsQuery.getKey = (variables?: GetRecentBatchJobsQueryVariables) => variables === undefined ? ['GetRecentBatchJobs.infinite'] : ['GetRecentBatchJobs.infinite', variables];


useGetRecentBatchJobsQuery.fetcher = (variables?: GetRecentBatchJobsQueryVariables, options?: RequestInit['headers']) => fetcher<GetRecentBatchJobsQuery, GetRecentBatchJobsQueryVariables>(GetRecentBatchJobsDocument, variables, options);

export const GetBatchJobLogDocument = new TypedDocumentString(`
    query GetBatchJobLog($executionId: Int!, $jobName: String!) {
  batchJobLog(executionId: $executionId, jobName: $jobName)
}
    `);

export const useGetBatchJobLogQuery = <
      TData = GetBatchJobLogQuery,
      TError = unknown
    >(
      variables: GetBatchJobLogQueryVariables,
      options?: Omit<UseQueryOptions<GetBatchJobLogQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetBatchJobLogQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetBatchJobLogQuery, TError, TData>(
      {
    queryKey: ['GetBatchJobLog', variables],
    queryFn: fetcher<GetBatchJobLogQuery, GetBatchJobLogQueryVariables>(GetBatchJobLogDocument, variables),
    ...options
  }
    )};

useGetBatchJobLogQuery.getKey = (variables: GetBatchJobLogQueryVariables) => ['GetBatchJobLog', variables];

export const useInfiniteGetBatchJobLogQuery = <
      TData = InfiniteData<GetBatchJobLogQuery>,
      TError = unknown
    >(
      variables: GetBatchJobLogQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetBatchJobLogQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetBatchJobLogQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetBatchJobLogQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? ['GetBatchJobLog.infinite', variables],
      queryFn: (metaData) => fetcher<GetBatchJobLogQuery, GetBatchJobLogQueryVariables>(GetBatchJobLogDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetBatchJobLogQuery.getKey = (variables: GetBatchJobLogQueryVariables) => ['GetBatchJobLog.infinite', variables];


useGetBatchJobLogQuery.fetcher = (variables: GetBatchJobLogQueryVariables, options?: RequestInit['headers']) => fetcher<GetBatchJobLogQuery, GetBatchJobLogQueryVariables>(GetBatchJobLogDocument, variables, options);

export const TriggerJobDocument = new TypedDocumentString(`
    mutation TriggerJob($jobName: String!, $parameters: JSON) {
  triggerJob(jobName: $jobName, parameters: $parameters) {
    batchJob {
      executionId
      jobName
      status
      startTime
    }
    errors {
      message
      field
      code
    }
  }
}
    `);

export const useTriggerJobMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<TriggerJobMutation, TError, TriggerJobMutationVariables, TContext>) => {
    
    return useMutation<TriggerJobMutation, TError, TriggerJobMutationVariables, TContext>(
      {
    mutationKey: ['TriggerJob'],
    mutationFn: (variables?: TriggerJobMutationVariables) => fetcher<TriggerJobMutation, TriggerJobMutationVariables>(TriggerJobDocument, variables)(),
    ...options
  }
    )};


useTriggerJobMutation.fetcher = (variables: TriggerJobMutationVariables, options?: RequestInit['headers']) => fetcher<TriggerJobMutation, TriggerJobMutationVariables>(TriggerJobDocument, variables, options);

export const ToggleJobSchedulerDocument = new TypedDocumentString(`
    mutation ToggleJobScheduler($jobName: String!, $paused: Boolean!) {
  toggleJobScheduler(jobName: $jobName, paused: $paused) {
    scheduler {
      jobName
      paused
      lastToggled
      toggledBy
    }
    errors {
      message
      field
      code
    }
  }
}
    `);

export const useToggleJobSchedulerMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<ToggleJobSchedulerMutation, TError, ToggleJobSchedulerMutationVariables, TContext>) => {
    
    return useMutation<ToggleJobSchedulerMutation, TError, ToggleJobSchedulerMutationVariables, TContext>(
      {
    mutationKey: ['ToggleJobScheduler'],
    mutationFn: (variables?: ToggleJobSchedulerMutationVariables) => fetcher<ToggleJobSchedulerMutation, ToggleJobSchedulerMutationVariables>(ToggleJobSchedulerDocument, variables)(),
    ...options
  }
    )};


useToggleJobSchedulerMutation.fetcher = (variables: ToggleJobSchedulerMutationVariables, options?: RequestInit['headers']) => fetcher<ToggleJobSchedulerMutation, ToggleJobSchedulerMutationVariables>(ToggleJobSchedulerDocument, variables, options);

export const GetUserPreferencesDocument = new TypedDocumentString(`
    query GetUserPreferences {
  preferences {
    favoriteComics
    lastReadDates {
      comicId
      date
    }
    displaySettings
  }
}
    `);

export const useGetUserPreferencesQuery = <
      TData = GetUserPreferencesQuery,
      TError = unknown
    >(
      variables?: GetUserPreferencesQueryVariables,
      options?: Omit<UseQueryOptions<GetUserPreferencesQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetUserPreferencesQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetUserPreferencesQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetUserPreferences'] : ['GetUserPreferences', variables],
    queryFn: fetcher<GetUserPreferencesQuery, GetUserPreferencesQueryVariables>(GetUserPreferencesDocument, variables),
    ...options
  }
    )};

useGetUserPreferencesQuery.getKey = (variables?: GetUserPreferencesQueryVariables) => variables === undefined ? ['GetUserPreferences'] : ['GetUserPreferences', variables];

export const useInfiniteGetUserPreferencesQuery = <
      TData = InfiniteData<GetUserPreferencesQuery>,
      TError = unknown
    >(
      variables: GetUserPreferencesQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetUserPreferencesQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetUserPreferencesQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetUserPreferencesQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetUserPreferences.infinite'] : ['GetUserPreferences.infinite', variables],
      queryFn: (metaData) => fetcher<GetUserPreferencesQuery, GetUserPreferencesQueryVariables>(GetUserPreferencesDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetUserPreferencesQuery.getKey = (variables?: GetUserPreferencesQueryVariables) => variables === undefined ? ['GetUserPreferences.infinite'] : ['GetUserPreferences.infinite', variables];


useGetUserPreferencesQuery.fetcher = (variables?: GetUserPreferencesQueryVariables, options?: RequestInit['headers']) => fetcher<GetUserPreferencesQuery, GetUserPreferencesQueryVariables>(GetUserPreferencesDocument, variables, options);

export const GetComicsDocument = new TypedDocumentString(`
    query GetComics($first: Int, $after: String) {
  comics(first: $first, after: $after) {
    edges {
      node {
        id
        name
        newest
        avatarUrl
        lastStrip {
          imageUrl
          date
        }
      }
    }
    pageInfo {
      hasNextPage
      endCursor
    }
  }
}
    `);

export const useGetComicsQuery = <
      TData = GetComicsQuery,
      TError = unknown
    >(
      variables?: GetComicsQueryVariables,
      options?: Omit<UseQueryOptions<GetComicsQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetComicsQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetComicsQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetComics'] : ['GetComics', variables],
    queryFn: fetcher<GetComicsQuery, GetComicsQueryVariables>(GetComicsDocument, variables),
    ...options
  }
    )};

useGetComicsQuery.getKey = (variables?: GetComicsQueryVariables) => variables === undefined ? ['GetComics'] : ['GetComics', variables];

export const useInfiniteGetComicsQuery = <
      TData = InfiniteData<GetComicsQuery>,
      TError = unknown
    >(
      variables: GetComicsQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetComicsQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetComicsQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetComicsQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetComics.infinite'] : ['GetComics.infinite', variables],
      queryFn: (metaData) => fetcher<GetComicsQuery, GetComicsQueryVariables>(GetComicsDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetComicsQuery.getKey = (variables?: GetComicsQueryVariables) => variables === undefined ? ['GetComics.infinite'] : ['GetComics.infinite', variables];


useGetComicsQuery.fetcher = (variables?: GetComicsQueryVariables, options?: RequestInit['headers']) => fetcher<GetComicsQuery, GetComicsQueryVariables>(GetComicsDocument, variables, options);

export const GetComicDocument = new TypedDocumentString(`
    query GetComic($id: Int!) {
  comic(id: $id) {
    id
    name
    description
    author
    source
    oldest
    newest
    avatarUrl
    lastStrip {
      imageUrl
      date
      width
      height
    }
  }
}
    `);

export const useGetComicQuery = <
      TData = GetComicQuery,
      TError = unknown
    >(
      variables: GetComicQueryVariables,
      options?: Omit<UseQueryOptions<GetComicQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetComicQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetComicQuery, TError, TData>(
      {
    queryKey: ['GetComic', variables],
    queryFn: fetcher<GetComicQuery, GetComicQueryVariables>(GetComicDocument, variables),
    ...options
  }
    )};

useGetComicQuery.getKey = (variables: GetComicQueryVariables) => ['GetComic', variables];

export const useInfiniteGetComicQuery = <
      TData = InfiniteData<GetComicQuery>,
      TError = unknown
    >(
      variables: GetComicQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetComicQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetComicQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetComicQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? ['GetComic.infinite', variables],
      queryFn: (metaData) => fetcher<GetComicQuery, GetComicQueryVariables>(GetComicDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetComicQuery.getKey = (variables: GetComicQueryVariables) => ['GetComic.infinite', variables];


useGetComicQuery.fetcher = (variables: GetComicQueryVariables, options?: RequestInit['headers']) => fetcher<GetComicQuery, GetComicQueryVariables>(GetComicDocument, variables, options);

export const SearchComicsDocument = new TypedDocumentString(`
    query SearchComics($query: String!) {
  search(query: $query) {
    comics {
      id
      name
      newest
      avatarUrl
      lastStrip {
        imageUrl
        date
      }
    }
  }
}
    `);

export const useSearchComicsQuery = <
      TData = SearchComicsQuery,
      TError = unknown
    >(
      variables: SearchComicsQueryVariables,
      options?: Omit<UseQueryOptions<SearchComicsQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<SearchComicsQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<SearchComicsQuery, TError, TData>(
      {
    queryKey: ['SearchComics', variables],
    queryFn: fetcher<SearchComicsQuery, SearchComicsQueryVariables>(SearchComicsDocument, variables),
    ...options
  }
    )};

useSearchComicsQuery.getKey = (variables: SearchComicsQueryVariables) => ['SearchComics', variables];

export const useInfiniteSearchComicsQuery = <
      TData = InfiniteData<SearchComicsQuery>,
      TError = unknown
    >(
      variables: SearchComicsQueryVariables,
      options: Omit<UseInfiniteQueryOptions<SearchComicsQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<SearchComicsQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<SearchComicsQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? ['SearchComics.infinite', variables],
      queryFn: (metaData) => fetcher<SearchComicsQuery, SearchComicsQueryVariables>(SearchComicsDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteSearchComicsQuery.getKey = (variables: SearchComicsQueryVariables) => ['SearchComics.infinite', variables];


useSearchComicsQuery.fetcher = (variables: SearchComicsQueryVariables, options?: RequestInit['headers']) => fetcher<SearchComicsQuery, SearchComicsQueryVariables>(SearchComicsDocument, variables, options);

export const AddFavoriteDocument = new TypedDocumentString(`
    mutation AddFavorite($comicId: Int!) {
  addFavorite(comicId: $comicId) {
    preference {
      favoriteComics
    }
    errors {
      message
      field
      code
    }
  }
}
    `);

export const useAddFavoriteMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<AddFavoriteMutation, TError, AddFavoriteMutationVariables, TContext>) => {
    
    return useMutation<AddFavoriteMutation, TError, AddFavoriteMutationVariables, TContext>(
      {
    mutationKey: ['AddFavorite'],
    mutationFn: (variables?: AddFavoriteMutationVariables) => fetcher<AddFavoriteMutation, AddFavoriteMutationVariables>(AddFavoriteDocument, variables)(),
    ...options
  }
    )};


useAddFavoriteMutation.fetcher = (variables: AddFavoriteMutationVariables, options?: RequestInit['headers']) => fetcher<AddFavoriteMutation, AddFavoriteMutationVariables>(AddFavoriteDocument, variables, options);

export const RemoveFavoriteDocument = new TypedDocumentString(`
    mutation RemoveFavorite($comicId: Int!) {
  removeFavorite(comicId: $comicId) {
    preference {
      favoriteComics
    }
    errors {
      message
      field
      code
    }
  }
}
    `);

export const useRemoveFavoriteMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<RemoveFavoriteMutation, TError, RemoveFavoriteMutationVariables, TContext>) => {
    
    return useMutation<RemoveFavoriteMutation, TError, RemoveFavoriteMutationVariables, TContext>(
      {
    mutationKey: ['RemoveFavorite'],
    mutationFn: (variables?: RemoveFavoriteMutationVariables) => fetcher<RemoveFavoriteMutation, RemoveFavoriteMutationVariables>(RemoveFavoriteDocument, variables)(),
    ...options
  }
    )};


useRemoveFavoriteMutation.fetcher = (variables: RemoveFavoriteMutationVariables, options?: RequestInit['headers']) => fetcher<RemoveFavoriteMutation, RemoveFavoriteMutationVariables>(RemoveFavoriteDocument, variables, options);

export const UpdateLastReadDocument = new TypedDocumentString(`
    mutation UpdateLastRead($comicId: Int!, $date: Date!) {
  updateLastRead(comicId: $comicId, date: $date) {
    preference {
      lastReadDates {
        comicId
        date
      }
    }
    errors {
      message
      field
      code
    }
  }
}
    `);

export const useUpdateLastReadMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<UpdateLastReadMutation, TError, UpdateLastReadMutationVariables, TContext>) => {
    
    return useMutation<UpdateLastReadMutation, TError, UpdateLastReadMutationVariables, TContext>(
      {
    mutationKey: ['UpdateLastRead'],
    mutationFn: (variables?: UpdateLastReadMutationVariables) => fetcher<UpdateLastReadMutation, UpdateLastReadMutationVariables>(UpdateLastReadDocument, variables)(),
    ...options
  }
    )};


useUpdateLastReadMutation.fetcher = (variables: UpdateLastReadMutationVariables, options?: RequestInit['headers']) => fetcher<UpdateLastReadMutation, UpdateLastReadMutationVariables>(UpdateLastReadDocument, variables, options);

export const UpdateDisplaySettingsDocument = new TypedDocumentString(`
    mutation UpdateDisplaySettings($settings: JSON!) {
  updateDisplaySettings(settings: $settings) {
    preference {
      displaySettings
    }
    errors {
      message
      field
      code
    }
  }
}
    `);

export const useUpdateDisplaySettingsMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<UpdateDisplaySettingsMutation, TError, UpdateDisplaySettingsMutationVariables, TContext>) => {
    
    return useMutation<UpdateDisplaySettingsMutation, TError, UpdateDisplaySettingsMutationVariables, TContext>(
      {
    mutationKey: ['UpdateDisplaySettings'],
    mutationFn: (variables?: UpdateDisplaySettingsMutationVariables) => fetcher<UpdateDisplaySettingsMutation, UpdateDisplaySettingsMutationVariables>(UpdateDisplaySettingsDocument, variables)(),
    ...options
  }
    )};


useUpdateDisplaySettingsMutation.fetcher = (variables: UpdateDisplaySettingsMutationVariables, options?: RequestInit['headers']) => fetcher<UpdateDisplaySettingsMutation, UpdateDisplaySettingsMutationVariables>(UpdateDisplaySettingsDocument, variables, options);

export const GetStripWindowDocument = new TypedDocumentString(`
    query GetStripWindow($comicId: Int!, $center: Date!, $before: Int!, $after: Int!) {
  comic(id: $comicId) {
    id
    name
    oldest
    newest
    avatarUrl
    stripWindow(center: $center, before: $before, after: $after) {
      date
      available
      imageUrl
      width
      height
      transcript
      altText
      images {
        url
        width
        height
        altText
      }
    }
  }
}
    `);

export const useGetStripWindowQuery = <
      TData = GetStripWindowQuery,
      TError = unknown
    >(
      variables: GetStripWindowQueryVariables,
      options?: Omit<UseQueryOptions<GetStripWindowQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetStripWindowQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetStripWindowQuery, TError, TData>(
      {
    queryKey: ['GetStripWindow', variables],
    queryFn: fetcher<GetStripWindowQuery, GetStripWindowQueryVariables>(GetStripWindowDocument, variables),
    ...options
  }
    )};

useGetStripWindowQuery.getKey = (variables: GetStripWindowQueryVariables) => ['GetStripWindow', variables];

export const useInfiniteGetStripWindowQuery = <
      TData = InfiniteData<GetStripWindowQuery>,
      TError = unknown
    >(
      variables: GetStripWindowQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetStripWindowQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetStripWindowQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetStripWindowQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? ['GetStripWindow.infinite', variables],
      queryFn: (metaData) => fetcher<GetStripWindowQuery, GetStripWindowQueryVariables>(GetStripWindowDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetStripWindowQuery.getKey = (variables: GetStripWindowQueryVariables) => ['GetStripWindow.infinite', variables];


useGetStripWindowQuery.fetcher = (variables: GetStripWindowQueryVariables, options?: RequestInit['headers']) => fetcher<GetStripWindowQuery, GetStripWindowQueryVariables>(GetStripWindowDocument, variables, options);

export const GetRandomStripDocument = new TypedDocumentString(`
    query GetRandomStrip($comicId: Int) {
  randomStrip(comicId: $comicId) {
    date
  }
}
    `);

export const useGetRandomStripQuery = <
      TData = GetRandomStripQuery,
      TError = unknown
    >(
      variables?: GetRandomStripQueryVariables,
      options?: Omit<UseQueryOptions<GetRandomStripQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetRandomStripQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetRandomStripQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetRandomStrip'] : ['GetRandomStrip', variables],
    queryFn: fetcher<GetRandomStripQuery, GetRandomStripQueryVariables>(GetRandomStripDocument, variables),
    ...options
  }
    )};

useGetRandomStripQuery.getKey = (variables?: GetRandomStripQueryVariables) => variables === undefined ? ['GetRandomStrip'] : ['GetRandomStrip', variables];

export const useInfiniteGetRandomStripQuery = <
      TData = InfiniteData<GetRandomStripQuery>,
      TError = unknown
    >(
      variables: GetRandomStripQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetRandomStripQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetRandomStripQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetRandomStripQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetRandomStrip.infinite'] : ['GetRandomStrip.infinite', variables],
      queryFn: (metaData) => fetcher<GetRandomStripQuery, GetRandomStripQueryVariables>(GetRandomStripDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetRandomStripQuery.getKey = (variables?: GetRandomStripQueryVariables) => variables === undefined ? ['GetRandomStrip.infinite'] : ['GetRandomStrip.infinite', variables];


useGetRandomStripQuery.fetcher = (variables?: GetRandomStripQueryVariables, options?: RequestInit['headers']) => fetcher<GetRandomStripQuery, GetRandomStripQueryVariables>(GetRandomStripDocument, variables, options);

export const GetStripAvailabilityDocument = new TypedDocumentString(`
    query GetStripAvailability($comicId: Int!, $early: [Date!]!, $late: [Date!]!) {
  comic(id: $comicId) {
    id
    early: strips(dates: $early) {
      date
      available
    }
    late: strips(dates: $late) {
      date
      available
    }
  }
}
    `);

export const useGetStripAvailabilityQuery = <
      TData = GetStripAvailabilityQuery,
      TError = unknown
    >(
      variables: GetStripAvailabilityQueryVariables,
      options?: Omit<UseQueryOptions<GetStripAvailabilityQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetStripAvailabilityQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetStripAvailabilityQuery, TError, TData>(
      {
    queryKey: ['GetStripAvailability', variables],
    queryFn: fetcher<GetStripAvailabilityQuery, GetStripAvailabilityQueryVariables>(GetStripAvailabilityDocument, variables),
    ...options
  }
    )};

useGetStripAvailabilityQuery.getKey = (variables: GetStripAvailabilityQueryVariables) => ['GetStripAvailability', variables];

export const useInfiniteGetStripAvailabilityQuery = <
      TData = InfiniteData<GetStripAvailabilityQuery>,
      TError = unknown
    >(
      variables: GetStripAvailabilityQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetStripAvailabilityQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetStripAvailabilityQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetStripAvailabilityQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? ['GetStripAvailability.infinite', variables],
      queryFn: (metaData) => fetcher<GetStripAvailabilityQuery, GetStripAvailabilityQueryVariables>(GetStripAvailabilityDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetStripAvailabilityQuery.getKey = (variables: GetStripAvailabilityQueryVariables) => ['GetStripAvailability.infinite', variables];


useGetStripAvailabilityQuery.fetcher = (variables: GetStripAvailabilityQueryVariables, options?: RequestInit['headers']) => fetcher<GetStripAvailabilityQuery, GetStripAvailabilityQueryVariables>(GetStripAvailabilityDocument, variables, options);

export const GetComicsForDateDocument = new TypedDocumentString(`
    query GetComicsForDate($first: Int, $after: String, $date: Date!) {
  comics(first: $first, after: $after) {
    pageInfo {
      hasNextPage
      endCursor
    }
    edges {
      node {
        id
        name
        avatarUrl
        oldest
        newest
        strip(date: $date) {
          date
          available
          imageUrl
          width
          height
          transcript
          altText
          images {
            url
            width
            height
            altText
          }
        }
      }
    }
  }
}
    `);

export const useGetComicsForDateQuery = <
      TData = GetComicsForDateQuery,
      TError = unknown
    >(
      variables: GetComicsForDateQueryVariables,
      options?: Omit<UseQueryOptions<GetComicsForDateQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetComicsForDateQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetComicsForDateQuery, TError, TData>(
      {
    queryKey: ['GetComicsForDate', variables],
    queryFn: fetcher<GetComicsForDateQuery, GetComicsForDateQueryVariables>(GetComicsForDateDocument, variables),
    ...options
  }
    )};

useGetComicsForDateQuery.getKey = (variables: GetComicsForDateQueryVariables) => ['GetComicsForDate', variables];

export const useInfiniteGetComicsForDateQuery = <
      TData = InfiniteData<GetComicsForDateQuery>,
      TError = unknown
    >(
      variables: GetComicsForDateQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetComicsForDateQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetComicsForDateQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetComicsForDateQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? ['GetComicsForDate.infinite', variables],
      queryFn: (metaData) => fetcher<GetComicsForDateQuery, GetComicsForDateQueryVariables>(GetComicsForDateDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetComicsForDateQuery.getKey = (variables: GetComicsForDateQueryVariables) => ['GetComicsForDate.infinite', variables];


useGetComicsForDateQuery.fetcher = (variables: GetComicsForDateQueryVariables, options?: RequestInit['headers']) => fetcher<GetComicsForDateQuery, GetComicsForDateQueryVariables>(GetComicsForDateDocument, variables, options);

export const GetCombinedMetricsDocument = new TypedDocumentString(`
    query GetCombinedMetrics {
  combinedMetrics {
    storage {
      totalBytes
      comicCount
      comics {
        comicId
        source
        comicName
        totalBytes
        imageCount
      }
    }
    access {
      totalAccesses
      comics {
        comicId
        source
        comicName
        accessCount
        averageAccessTimeMs
        lastAccessed
      }
    }
    lastUpdated
  }
}
    `);

export const useGetCombinedMetricsQuery = <
      TData = GetCombinedMetricsQuery,
      TError = unknown
    >(
      variables?: GetCombinedMetricsQueryVariables,
      options?: Omit<UseQueryOptions<GetCombinedMetricsQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetCombinedMetricsQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetCombinedMetricsQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetCombinedMetrics'] : ['GetCombinedMetrics', variables],
    queryFn: fetcher<GetCombinedMetricsQuery, GetCombinedMetricsQueryVariables>(GetCombinedMetricsDocument, variables),
    ...options
  }
    )};

useGetCombinedMetricsQuery.getKey = (variables?: GetCombinedMetricsQueryVariables) => variables === undefined ? ['GetCombinedMetrics'] : ['GetCombinedMetrics', variables];

export const useInfiniteGetCombinedMetricsQuery = <
      TData = InfiniteData<GetCombinedMetricsQuery>,
      TError = unknown
    >(
      variables: GetCombinedMetricsQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetCombinedMetricsQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetCombinedMetricsQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetCombinedMetricsQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetCombinedMetrics.infinite'] : ['GetCombinedMetrics.infinite', variables],
      queryFn: (metaData) => fetcher<GetCombinedMetricsQuery, GetCombinedMetricsQueryVariables>(GetCombinedMetricsDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetCombinedMetricsQuery.getKey = (variables?: GetCombinedMetricsQueryVariables) => variables === undefined ? ['GetCombinedMetrics.infinite'] : ['GetCombinedMetrics.infinite', variables];


useGetCombinedMetricsQuery.fetcher = (variables?: GetCombinedMetricsQueryVariables, options?: RequestInit['headers']) => fetcher<GetCombinedMetricsQuery, GetCombinedMetricsQueryVariables>(GetCombinedMetricsDocument, variables, options);

export const GetRetrievalHealthDocument = new TypedDocumentString(`
    query GetRetrievalHealth($days: Int, $errorLimit: Int) {
  retrievalHealth(days: $days, errorLimit: $errorLimit) {
    targetDate
    lastRun {
      executionId
      jobName
      status
      startTime
      durationMs
    }
    sources {
      source
      success
      unavailable
      rateLimited
      failed
    }
    todaysErrors {
      recovered
      record {
        ...RetrievalRecordFields
        comicId
        comicName
        source
      }
    }
    comics {
      comicId
      comicName
      source
      enabled
      active
      indexed
      publicationDays
      newest
      expectedLatest
      stale
      noNewStrips
      missingStreak
      latestError {
        ...RetrievalRecordFields
      }
      days {
        date
        outcome
        recovered
        retryPending
        record {
          ...RetrievalRecordFields
        }
      }
    }
  }
}
    fragment RetrievalRecordFields on RetrievalRecord {
  id
  comicDate
  stripNumber
  status
  errorMessage
  httpStatusCode
  retrievalDurationMs
  imageSize
  attemptedAt
  attempts
  firstFailure {
    status
    attemptedAt
  }
}`);

export const useGetRetrievalHealthQuery = <
      TData = GetRetrievalHealthQuery,
      TError = unknown
    >(
      variables?: GetRetrievalHealthQueryVariables,
      options?: Omit<UseQueryOptions<GetRetrievalHealthQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetRetrievalHealthQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetRetrievalHealthQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetRetrievalHealth'] : ['GetRetrievalHealth', variables],
    queryFn: fetcher<GetRetrievalHealthQuery, GetRetrievalHealthQueryVariables>(GetRetrievalHealthDocument, variables),
    ...options
  }
    )};

useGetRetrievalHealthQuery.getKey = (variables?: GetRetrievalHealthQueryVariables) => variables === undefined ? ['GetRetrievalHealth'] : ['GetRetrievalHealth', variables];

export const useInfiniteGetRetrievalHealthQuery = <
      TData = InfiniteData<GetRetrievalHealthQuery>,
      TError = unknown
    >(
      variables: GetRetrievalHealthQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetRetrievalHealthQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetRetrievalHealthQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetRetrievalHealthQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetRetrievalHealth.infinite'] : ['GetRetrievalHealth.infinite', variables],
      queryFn: (metaData) => fetcher<GetRetrievalHealthQuery, GetRetrievalHealthQueryVariables>(GetRetrievalHealthDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetRetrievalHealthQuery.getKey = (variables?: GetRetrievalHealthQueryVariables) => variables === undefined ? ['GetRetrievalHealth.infinite'] : ['GetRetrievalHealth.infinite', variables];


useGetRetrievalHealthQuery.fetcher = (variables?: GetRetrievalHealthQueryVariables, options?: RequestInit['headers']) => fetcher<GetRetrievalHealthQuery, GetRetrievalHealthQueryVariables>(GetRetrievalHealthDocument, variables, options);

export const RetryComicRetrievalDocument = new TypedDocumentString(`
    mutation RetryComicRetrieval($comicId: Int!, $date: Date!) {
  retryComicRetrieval(comicId: $comicId, date: $date) {
    queued
    errors {
      message
    }
  }
}
    `);

export const useRetryComicRetrievalMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<RetryComicRetrievalMutation, TError, RetryComicRetrievalMutationVariables, TContext>) => {
    
    return useMutation<RetryComicRetrievalMutation, TError, RetryComicRetrievalMutationVariables, TContext>(
      {
    mutationKey: ['RetryComicRetrieval'],
    mutationFn: (variables?: RetryComicRetrievalMutationVariables) => fetcher<RetryComicRetrievalMutation, RetryComicRetrievalMutationVariables>(RetryComicRetrievalDocument, variables)(),
    ...options
  }
    )};


useRetryComicRetrievalMutation.fetcher = (variables: RetryComicRetrievalMutationVariables, options?: RequestInit['headers']) => fetcher<RetryComicRetrievalMutation, RetryComicRetrievalMutationVariables>(RetryComicRetrievalDocument, variables, options);

export const GetSourcesDocument = new TypedDocumentString(`
    query GetSources {
  sources {
    id
    displayName
    kind
    hasCatalog
    catalogCount
    configuredCount
    activeCount
    lastRefreshed
    lastRefreshError
    refreshing
    fullArchives {
      id
      archive {
        status
        copiedFromDev
        stripsLeft
        stripsGivenUp
      }
    }
    settings {
      userAgent
      throttleMinDelayMs
      throttleMaxDelayMs
      retryMaxAttempts
      retryInitialBackoffMs
      retryMaxBackoffMs
      backfillEnabled
      backfillMaxDaysBack
      backfillMaxPerRun
      backfillMaxPerDay
      backfillRecentDays
      backfillPreferColor
    }
  }
}
    `);

export const useGetSourcesQuery = <
      TData = GetSourcesQuery,
      TError = unknown
    >(
      variables?: GetSourcesQueryVariables,
      options?: Omit<UseQueryOptions<GetSourcesQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetSourcesQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetSourcesQuery, TError, TData>(
      {
    queryKey: variables === undefined ? ['GetSources'] : ['GetSources', variables],
    queryFn: fetcher<GetSourcesQuery, GetSourcesQueryVariables>(GetSourcesDocument, variables),
    ...options
  }
    )};

useGetSourcesQuery.getKey = (variables?: GetSourcesQueryVariables) => variables === undefined ? ['GetSources'] : ['GetSources', variables];

export const useInfiniteGetSourcesQuery = <
      TData = InfiniteData<GetSourcesQuery>,
      TError = unknown
    >(
      variables: GetSourcesQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetSourcesQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetSourcesQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetSourcesQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? variables === undefined ? ['GetSources.infinite'] : ['GetSources.infinite', variables],
      queryFn: (metaData) => fetcher<GetSourcesQuery, GetSourcesQueryVariables>(GetSourcesDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetSourcesQuery.getKey = (variables?: GetSourcesQueryVariables) => variables === undefined ? ['GetSources.infinite'] : ['GetSources.infinite', variables];


useGetSourcesQuery.fetcher = (variables?: GetSourcesQueryVariables, options?: RequestInit['headers']) => fetcher<GetSourcesQuery, GetSourcesQueryVariables>(GetSourcesDocument, variables, options);

export const GetSourceCatalogDocument = new TypedDocumentString(`
    query GetSourceCatalog($id: String!, $first: Int, $after: String) {
  source(id: $id) {
    id
    displayName
    kind
    hasCatalog
    canDetectStart
    catalogCount
    configuredCount
    activeCount
    lastRefreshed
    lastRefreshError
    refreshing
    catalog(first: $first, after: $after) {
      pageInfo {
        hasNextPage
        endCursor
      }
      edges {
        node {
          identifier
          name
          author
          description
          tags
          pageUrl
          thumbnailUrl
          thumbnailPending
          startDate
          startStripNumber
          removedAt
          comic {
            ...SourceComicFields
          }
        }
      }
    }
    orphans {
      ...SourceComicFields
    }
  }
}
    fragment SourceComicFields on Comic {
  id
  name
  sourceIdentifier
  enabled
  active
  avatarUrl
  avatarAvailable
  avatarPending
  oldest
  firstStripNumber
  sourceStartDate
  startSource
  startPending
  reportedStartDate
  reportedStartStripNumber
  archive {
    status
    copiedFromDev
    completedAt
    stripsLeft
    stripsGivenUp
  }
}`);

export const useGetSourceCatalogQuery = <
      TData = GetSourceCatalogQuery,
      TError = unknown
    >(
      variables: GetSourceCatalogQueryVariables,
      options?: Omit<UseQueryOptions<GetSourceCatalogQuery, TError, TData>, 'queryKey'> & { queryKey?: UseQueryOptions<GetSourceCatalogQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useQuery<GetSourceCatalogQuery, TError, TData>(
      {
    queryKey: ['GetSourceCatalog', variables],
    queryFn: fetcher<GetSourceCatalogQuery, GetSourceCatalogQueryVariables>(GetSourceCatalogDocument, variables),
    ...options
  }
    )};

useGetSourceCatalogQuery.getKey = (variables: GetSourceCatalogQueryVariables) => ['GetSourceCatalog', variables];

export const useInfiniteGetSourceCatalogQuery = <
      TData = InfiniteData<GetSourceCatalogQuery>,
      TError = unknown
    >(
      variables: GetSourceCatalogQueryVariables,
      options: Omit<UseInfiniteQueryOptions<GetSourceCatalogQuery, TError, TData>, 'queryKey'> & { queryKey?: UseInfiniteQueryOptions<GetSourceCatalogQuery, TError, TData>['queryKey'] }
    ) => {
    
    return useInfiniteQuery<GetSourceCatalogQuery, TError, TData>(
      (() => {
    const { queryKey: optionsQueryKey, ...restOptions } = options;
    return {
      queryKey: optionsQueryKey ?? ['GetSourceCatalog.infinite', variables],
      queryFn: (metaData) => fetcher<GetSourceCatalogQuery, GetSourceCatalogQueryVariables>(GetSourceCatalogDocument, {...variables, ...(metaData.pageParam ?? {})})(),
      ...restOptions
    }
  })()
    )};

useInfiniteGetSourceCatalogQuery.getKey = (variables: GetSourceCatalogQueryVariables) => ['GetSourceCatalog.infinite', variables];


useGetSourceCatalogQuery.fetcher = (variables: GetSourceCatalogQueryVariables, options?: RequestInit['headers']) => fetcher<GetSourceCatalogQuery, GetSourceCatalogQueryVariables>(GetSourceCatalogDocument, variables, options);

export const RefreshSourceCatalogDocument = new TypedDocumentString(`
    mutation RefreshSourceCatalog($source: String!) {
  refreshSourceCatalog(source: $source) {
    batchJob {
      executionId
      status
    }
    errors {
      message
      field
    }
  }
}
    `);

export const useRefreshSourceCatalogMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<RefreshSourceCatalogMutation, TError, RefreshSourceCatalogMutationVariables, TContext>) => {
    
    return useMutation<RefreshSourceCatalogMutation, TError, RefreshSourceCatalogMutationVariables, TContext>(
      {
    mutationKey: ['RefreshSourceCatalog'],
    mutationFn: (variables?: RefreshSourceCatalogMutationVariables) => fetcher<RefreshSourceCatalogMutation, RefreshSourceCatalogMutationVariables>(RefreshSourceCatalogDocument, variables)(),
    ...options
  }
    )};


useRefreshSourceCatalogMutation.fetcher = (variables: RefreshSourceCatalogMutationVariables, options?: RequestInit['headers']) => fetcher<RefreshSourceCatalogMutation, RefreshSourceCatalogMutationVariables>(RefreshSourceCatalogDocument, variables, options);

export const AddComicFromCatalogDocument = new TypedDocumentString(`
    mutation AddComicFromCatalog($input: AddComicFromCatalogInput!) {
  addComicFromCatalog(input: $input) {
    comic {
      ...SourceComicFields
    }
    errors {
      message
      field
      code
    }
  }
}
    fragment SourceComicFields on Comic {
  id
  name
  sourceIdentifier
  enabled
  active
  avatarUrl
  avatarAvailable
  avatarPending
  oldest
  firstStripNumber
  sourceStartDate
  startSource
  startPending
  reportedStartDate
  reportedStartStripNumber
  archive {
    status
    copiedFromDev
    completedAt
    stripsLeft
    stripsGivenUp
  }
}`);

export const useAddComicFromCatalogMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<AddComicFromCatalogMutation, TError, AddComicFromCatalogMutationVariables, TContext>) => {
    
    return useMutation<AddComicFromCatalogMutation, TError, AddComicFromCatalogMutationVariables, TContext>(
      {
    mutationKey: ['AddComicFromCatalog'],
    mutationFn: (variables?: AddComicFromCatalogMutationVariables) => fetcher<AddComicFromCatalogMutation, AddComicFromCatalogMutationVariables>(AddComicFromCatalogDocument, variables)(),
    ...options
  }
    )};


useAddComicFromCatalogMutation.fetcher = (variables: AddComicFromCatalogMutationVariables, options?: RequestInit['headers']) => fetcher<AddComicFromCatalogMutation, AddComicFromCatalogMutationVariables>(AddComicFromCatalogDocument, variables, options);

export const UpdateSourceComicDocument = new TypedDocumentString(`
    mutation UpdateSourceComic($id: Int!, $input: UpdateComicInput!) {
  updateComic(id: $id, input: $input) {
    comic {
      ...SourceComicFields
    }
    errors {
      message
      field
      code
    }
  }
}
    fragment SourceComicFields on Comic {
  id
  name
  sourceIdentifier
  enabled
  active
  avatarUrl
  avatarAvailable
  avatarPending
  oldest
  firstStripNumber
  sourceStartDate
  startSource
  startPending
  reportedStartDate
  reportedStartStripNumber
  archive {
    status
    copiedFromDev
    completedAt
    stripsLeft
    stripsGivenUp
  }
}`);

export const useUpdateSourceComicMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<UpdateSourceComicMutation, TError, UpdateSourceComicMutationVariables, TContext>) => {
    
    return useMutation<UpdateSourceComicMutation, TError, UpdateSourceComicMutationVariables, TContext>(
      {
    mutationKey: ['UpdateSourceComic'],
    mutationFn: (variables?: UpdateSourceComicMutationVariables) => fetcher<UpdateSourceComicMutation, UpdateSourceComicMutationVariables>(UpdateSourceComicDocument, variables)(),
    ...options
  }
    )};


useUpdateSourceComicMutation.fetcher = (variables: UpdateSourceComicMutationVariables, options?: RequestInit['headers']) => fetcher<UpdateSourceComicMutation, UpdateSourceComicMutationVariables>(UpdateSourceComicDocument, variables, options);

export const FetchComicAvatarDocument = new TypedDocumentString(`
    mutation FetchComicAvatar($id: Int!) {
  fetchComicAvatar(id: $id) {
    queued
    errors {
      message
    }
  }
}
    `);

export const useFetchComicAvatarMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<FetchComicAvatarMutation, TError, FetchComicAvatarMutationVariables, TContext>) => {
    
    return useMutation<FetchComicAvatarMutation, TError, FetchComicAvatarMutationVariables, TContext>(
      {
    mutationKey: ['FetchComicAvatar'],
    mutationFn: (variables?: FetchComicAvatarMutationVariables) => fetcher<FetchComicAvatarMutation, FetchComicAvatarMutationVariables>(FetchComicAvatarDocument, variables)(),
    ...options
  }
    )};


useFetchComicAvatarMutation.fetcher = (variables: FetchComicAvatarMutationVariables, options?: RequestInit['headers']) => fetcher<FetchComicAvatarMutation, FetchComicAvatarMutationVariables>(FetchComicAvatarDocument, variables, options);

export const DetectComicStartDocument = new TypedDocumentString(`
    mutation DetectComicStart($id: Int!) {
  detectComicStart(id: $id) {
    queued
    errors {
      message
    }
  }
}
    `);

export const useDetectComicStartMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<DetectComicStartMutation, TError, DetectComicStartMutationVariables, TContext>) => {
    
    return useMutation<DetectComicStartMutation, TError, DetectComicStartMutationVariables, TContext>(
      {
    mutationKey: ['DetectComicStart'],
    mutationFn: (variables?: DetectComicStartMutationVariables) => fetcher<DetectComicStartMutation, DetectComicStartMutationVariables>(DetectComicStartDocument, variables)(),
    ...options
  }
    )};


useDetectComicStartMutation.fetcher = (variables: DetectComicStartMutationVariables, options?: RequestInit['headers']) => fetcher<DetectComicStartMutation, DetectComicStartMutationVariables>(DetectComicStartDocument, variables, options);

export const SetComicFullArchiveDocument = new TypedDocumentString(`
    mutation SetComicFullArchive($comicId: Int!, $enabled: Boolean!) {
  setComicFullArchive(comicId: $comicId, enabled: $enabled) {
    comic {
      ...SourceComicFields
    }
    errors {
      message
    }
  }
}
    fragment SourceComicFields on Comic {
  id
  name
  sourceIdentifier
  enabled
  active
  avatarUrl
  avatarAvailable
  avatarPending
  oldest
  firstStripNumber
  sourceStartDate
  startSource
  startPending
  reportedStartDate
  reportedStartStripNumber
  archive {
    status
    copiedFromDev
    completedAt
    stripsLeft
    stripsGivenUp
  }
}`);

export const useSetComicFullArchiveMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<SetComicFullArchiveMutation, TError, SetComicFullArchiveMutationVariables, TContext>) => {
    
    return useMutation<SetComicFullArchiveMutation, TError, SetComicFullArchiveMutationVariables, TContext>(
      {
    mutationKey: ['SetComicFullArchive'],
    mutationFn: (variables?: SetComicFullArchiveMutationVariables) => fetcher<SetComicFullArchiveMutation, SetComicFullArchiveMutationVariables>(SetComicFullArchiveDocument, variables)(),
    ...options
  }
    )};


useSetComicFullArchiveMutation.fetcher = (variables: SetComicFullArchiveMutationVariables, options?: RequestInit['headers']) => fetcher<SetComicFullArchiveMutation, SetComicFullArchiveMutationVariables>(SetComicFullArchiveDocument, variables, options);

export const RetryGivenUpStripsDocument = new TypedDocumentString(`
    mutation RetryGivenUpStrips($comicId: Int!) {
  retryGivenUpStrips(comicId: $comicId) {
    strips
    errors {
      message
    }
  }
}
    `);

export const useRetryGivenUpStripsMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<RetryGivenUpStripsMutation, TError, RetryGivenUpStripsMutationVariables, TContext>) => {
    
    return useMutation<RetryGivenUpStripsMutation, TError, RetryGivenUpStripsMutationVariables, TContext>(
      {
    mutationKey: ['RetryGivenUpStrips'],
    mutationFn: (variables?: RetryGivenUpStripsMutationVariables) => fetcher<RetryGivenUpStripsMutation, RetryGivenUpStripsMutationVariables>(RetryGivenUpStripsDocument, variables)(),
    ...options
  }
    )};


useRetryGivenUpStripsMutation.fetcher = (variables: RetryGivenUpStripsMutationVariables, options?: RequestInit['headers']) => fetcher<RetryGivenUpStripsMutation, RetryGivenUpStripsMutationVariables>(RetryGivenUpStripsDocument, variables, options);

export const RequestCatalogThumbnailsDocument = new TypedDocumentString(`
    mutation RequestCatalogThumbnails($source: String!, $identifiers: [String!]!) {
  requestCatalogThumbnails(source: $source, identifiers: $identifiers) {
    queued
  }
}
    `);

export const useRequestCatalogThumbnailsMutation = <
      TError = unknown,
      TContext = unknown
    >(options?: UseMutationOptions<RequestCatalogThumbnailsMutation, TError, RequestCatalogThumbnailsMutationVariables, TContext>) => {
    
    return useMutation<RequestCatalogThumbnailsMutation, TError, RequestCatalogThumbnailsMutationVariables, TContext>(
      {
    mutationKey: ['RequestCatalogThumbnails'],
    mutationFn: (variables?: RequestCatalogThumbnailsMutationVariables) => fetcher<RequestCatalogThumbnailsMutation, RequestCatalogThumbnailsMutationVariables>(RequestCatalogThumbnailsDocument, variables)(),
    ...options
  }
    )};


useRequestCatalogThumbnailsMutation.fetcher = (variables: RequestCatalogThumbnailsMutationVariables, options?: RequestInit['headers']) => fetcher<RequestCatalogThumbnailsMutation, RequestCatalogThumbnailsMutationVariables>(RequestCatalogThumbnailsDocument, variables, options);
