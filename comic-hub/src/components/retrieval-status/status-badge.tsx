import { RetrievalStatusEnum } from '@/generated/graphql';
import { STATUS_TONES } from '@/lib/status-tones';
import { statusLabel } from './health';

const statusColors: Record<RetrievalStatusEnum, string> = {
  [RetrievalStatusEnum.Success]: STATUS_TONES.success,
  [RetrievalStatusEnum.AuthenticationError]: STATUS_TONES.error,
  [RetrievalStatusEnum.NetworkError]: STATUS_TONES.error,
  [RetrievalStatusEnum.ParsingError]: STATUS_TONES.error,
  [RetrievalStatusEnum.RateLimited]: STATUS_TONES.warning,
  [RetrievalStatusEnum.StorageError]: STATUS_TONES.error,
  [RetrievalStatusEnum.ComicUnavailable]: STATUS_TONES.warning,
  [RetrievalStatusEnum.UnknownError]: STATUS_TONES.neutral,
};

export function StatusBadge({ status }: { status: RetrievalStatusEnum }) {
  return (
    <span className={`inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap ${statusColors[status]}`}>
      {statusLabel(status)}
    </span>
  );
}
