import type { Metadata } from 'next';
import { comicTitle } from '@/lib/comic-title';

export async function generateMetadata({ params }: { params: Promise<{ id: string }> }): Promise<Metadata> {
  const { id } = await params;
  const name = await comicTitle(id);
  // Without a name (an unknown comic) the section's "Library" would be wrong
  return { title: name ?? { absolute: 'Comics Hub' } };
}

export default function Layout({ children }: { children: React.ReactNode }) {
  return children;
}
