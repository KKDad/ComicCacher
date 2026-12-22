'use client';

import Link from 'next/link';
import { Avatar, AvatarImage, AvatarFallback } from '@/components/ui/avatar';
import { initials } from '@/lib/initials';

interface FavoriteCardProps {
  comic: {
    id: number;
    name: string;
    avatarUrl?: string | null;
  };
}

export function FavoriteCard({ comic }: FavoriteCardProps) {
  return (
    <Link
      href={`/comics/${comic.id}`}
      className="flex-shrink-0 w-[140px] group"
    >
      <div className="space-y-2">
        <Avatar aria-hidden="true" className="h-[140px] w-[140px] ring-2 ring-border group-hover:ring-primary transition-all">
          {comic.avatarUrl && (
            <AvatarImage src={comic.avatarUrl} alt="" />
          )}
          <AvatarFallback className="bg-primary-subtle text-primary text-2xl font-semibold">
            {initials(comic.name)}
          </AvatarFallback>
        </Avatar>
        <p className="text-sm font-medium text-center text-ink truncate group-hover:text-primary transition-colors">
          {comic.name}
        </p>
      </div>
    </Link>
  );
}
