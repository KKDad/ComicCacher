import { initials, thumbnailInitials } from './initials';

describe('initials', () => {
  it.each([
    ['Calvin and Hobbes', 'CA'],
    ['Garfield', 'G'],
    ['jane smith', 'JS'],
    ['A B C D E', 'AB'],
    ['Two  Spaces', 'TS'],
    ['', ''],
  ])('%s → %s', (name, expected) => {
    expect(initials(name)).toBe(expected);
  });
});

describe('thumbnailInitials', () => {
  it.each([
    ['Calvin and Hobbes', 'CA'],
    ['Peanuts', 'PE'],
    ['9 to 5', '9T'],
    ['Hagar – The Horrible', 'HT'],
    ['!!!', '?'],
  ])('%s → %s', (name, expected) => {
    expect(thumbnailInitials(name)).toBe(expected);
  });
});
