import type { GetComicsQuery } from '@/generated/graphql';
import { ALL_COMICS_OPTIONS, ALL_COMICS_VARIABLES } from './all-comics-query';

function page(hasNextPage: boolean): GetComicsQuery {
  return {
    comics: { totalCount: 0, edges: [], pageInfo: { hasNextPage, hasPreviousPage: false, startCursor: null, endCursor: 'c1' } },
  };
}

describe('all comics query', () => {
  it('asks for the backend maximum page size, starting without a cursor', () => {
    expect(ALL_COMICS_VARIABLES).toEqual({ first: 50 });
    expect(ALL_COMICS_OPTIONS.initialPageParam).toEqual({});
  });

  it.each([
    [true, { after: 'c1' }],
    [false, undefined],
  ])('when hasNextPage is %s the next page param is %o', (hasNextPage, expected) => {
    expect(ALL_COMICS_OPTIONS.getNextPageParam(page(hasNextPage))).toEqual(expected);
  });
});
