'use client';

import { useState, useEffect, useCallback, useRef } from 'react';
import Link from 'next/link';
import { useRouter, usePathname, useSearchParams } from 'next/navigation';
import { Search, X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Avatar, AvatarImage, AvatarFallback } from '@/components/ui/avatar';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { useUser } from '@/contexts/user-context';
import { useLogout } from '@/hooks/use-auth';
import { useUrlText } from '@/hooks/use-url-text';
import { getGravatarUrl } from '@/lib/gravatar';
import { initials } from '@/lib/initials';
import { isOperator } from '@/lib/roles';
import { AboutDialog } from './about-dialog';
import { Logo } from './logo';
import { operationsNavItems } from './nav-items';

interface SearchFieldProps {
  value: string;
  onChange: (value: string) => void;
  onClear: () => void;
  autoFocus?: boolean;
}

function SearchField({ value, onChange, onClear, autoFocus }: SearchFieldProps) {
  return (
    <div className="relative w-full" role="search">
      <Search className="absolute left-3 top-1/2 -translate-y-1/2 h-4 w-4 text-ink-muted" aria-hidden="true" />
      <Input
        type="search"
        placeholder="Search comics..."
        aria-label="Search comics"
        className="pl-9 pr-9 bg-canvas [&::-webkit-search-cancel-button]:hidden"
        value={value}
        autoFocus={autoFocus}
        onChange={(e) => onChange(e.target.value)}
      />
      {value && (
        <button
          type="button"
          onClick={onClear}
          aria-label="Clear search"
          className="absolute right-1 top-1/2 -translate-y-1/2 p-2 rounded-md text-ink-muted hover:text-ink"
        >
          <X className="h-4 w-4" />
        </button>
      )}
    </div>
  );
}

export function Header() {
  const user = useUser();
  const { logout } = useLogout();
  // Operators reach the operations pages from here on phones, where there's no sidebar
  const showOperations = isOperator(user?.roles ?? []);
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const urlQuery = pathname === '/comics' ? (searchParams.get('q') ?? '') : '';
  // The box keeps its own text, and takes the address's only when something else changed it (the back button, a link)
  const { text: searchValue, setText: setSearchValue, markWritten } = useUrlText(urlQuery);
  const [mobileSearchOpen, setMobileSearchOpen] = useState(false);
  const [aboutOpen, setAboutOpen] = useState(false);
  const accountButtonRef = useRef<HTMLButtonElement>(null);
  const [gravatarUrl, setGravatarUrl] = useState<string | null>(null);

  // Refining a search replaces the history entry; arriving from elsewhere pushes one.
  const navigateSearch = useCallback((value: string) => {
    const trimmed = value.trim();
    const onComics = pathname === '/comics';
    const navigate = onComics ? router.replace : router.push;
    if (trimmed) {
      markWritten(trimmed);
      navigate(`/comics?q=${encodeURIComponent(trimmed)}`);
    } else if (onComics) {
      markWritten('');
      navigate('/comics');
    }
  }, [router, pathname, markWritten]);

  // Debounced live search — updates the URL 300ms after the user stops typing
  useEffect(() => {
    if (searchValue.trim() === urlQuery) return;
    const timer = setTimeout(() => navigateSearch(searchValue), 300);
    return () => clearTimeout(timer);
  }, [searchValue, navigateSearch, urlQuery]);

  useEffect(() => {
    if (!user?.email) return;
    let cancelled = false;
    getGravatarUrl(user.email).then((url) => {
      if (!cancelled) setGravatarUrl(url);
    });
    return () => { cancelled = true; };
  }, [user?.email]);

  return (
    <header className="fixed top-0 left-0 right-0 z-sticky bg-chrome border-b border-border">
      <div className="flex items-center justify-between gap-4 h-[var(--header-height)] px-4 lg:px-6">
        <div className="flex items-center gap-4 flex-1 min-w-0">
          <Logo />

          <div className="hidden md:flex items-center flex-1 max-w-md">
            <SearchField
              value={searchValue}
              onChange={setSearchValue}
              onClear={() => setSearchValue('')}
            />
          </div>
        </div>

        <div className="flex items-center gap-2">
          <Button
            variant="ghost"
            size="icon"
            className="md:hidden"
            aria-label={mobileSearchOpen ? 'Close search' : 'Search comics'}
            aria-expanded={mobileSearchOpen}
            onClick={() => setMobileSearchOpen((v) => !v)}
          >
            {mobileSearchOpen ? <X className="h-5 w-5" /> : <Search className="h-5 w-5" />}
          </Button>

          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button
                ref={accountButtonRef}
                variant="ghost"
                size="icon"
                className="rounded-full"
                aria-label={`Account menu for ${user?.displayName ?? 'user'}`}
              >
                <Avatar className="h-8 w-8">
                  {gravatarUrl && <AvatarImage src={gravatarUrl} alt="" />}
                  <AvatarFallback className="bg-primary text-primary-foreground">
                    {user?.displayName ? initials(user.displayName) : 'U'}
                  </AvatarFallback>
                </Avatar>
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" className="w-56">
              <DropdownMenuLabel>
                <div className="flex flex-col space-y-1">
                  <p className="text-sm font-medium">{user?.displayName ?? '—'}</p>
                  <p className="text-xs text-ink-subtle">{user?.email ?? '—'}</p>
                </div>
              </DropdownMenuLabel>
              <DropdownMenuSeparator />
              <DropdownMenuItem asChild>
                <Link href="/preferences">Preferences</Link>
              </DropdownMenuItem>
              {showOperations && (
                <>
                  <DropdownMenuSeparator />
                  <DropdownMenuLabel className="text-xs font-semibold uppercase tracking-wider text-ink-subtle">
                    Operations
                  </DropdownMenuLabel>
                  {operationsNavItems.map((item) => (
                    <DropdownMenuItem key={item.href} asChild>
                      <Link href={item.href}>{item.label}</Link>
                    </DropdownMenuItem>
                  ))}
                </>
              )}
              <DropdownMenuSeparator />
              <DropdownMenuItem onSelect={() => setAboutOpen(true)}>About Comics Hub</DropdownMenuItem>
              <DropdownMenuSeparator />
              <DropdownMenuItem onClick={logout} className="text-error">
                Sign out
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
          <AboutDialog open={aboutOpen} onOpenChange={setAboutOpen} returnFocusRef={accountButtonRef} />
        </div>
      </div>

      {mobileSearchOpen && (
        <div className="md:hidden px-4 py-2 border-t border-border">
          <SearchField
            value={searchValue}
            onChange={setSearchValue}
            autoFocus
            onClear={() => {
              setSearchValue('');
              setMobileSearchOpen(false);
            }}
          />
        </div>
      )}
    </header>
  );
}
