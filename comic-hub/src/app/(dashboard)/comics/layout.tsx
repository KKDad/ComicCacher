import type { Metadata } from 'next';
import { TITLE_TEMPLATE } from '@/lib/site-title';

export const metadata: Metadata = { title: { default: 'Library', template: TITLE_TEMPLATE } };

export default function Layout({ children }: { children: React.ReactNode }) {
  return children;
}
