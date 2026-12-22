import 'server-only';
import { cache } from 'react';
import { serverGraphql } from '@/lib/auth/graphql-server';
import { GetComicDocument, type GetComicQuery } from '@/generated/graphql';

/** One lookup per render, shared by generateMetadata and the page. */
export const getComic = cache((id: number) => serverGraphql<GetComicQuery>(GetComicDocument.toString(), { id }));
