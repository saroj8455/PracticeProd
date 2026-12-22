import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { DatePipe } from '@angular/common';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatListModule } from '@angular/material/list';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatTooltipModule } from '@angular/material/tooltip';
import { catchError, filter, map, of, startWith, switchMap, timer } from 'rxjs';
import { isHandsetSignal } from '../core/layout';
import { ApiService } from '../core/api.service';
import { APP_ENV } from '../core/env';
import { toolLinks } from '../core/tools';
import { BrandLogoComponent } from '../shared/brand-logo.component';

interface NavItem { path: string; label: string; icon: string; }
type Health = { state: 'checking' } | { state: 'up'; ms: number } | { state: 'down' };

const SECTION_LABELS: Record<string, string> = {
  dashboard: 'Overview', orders: 'Orders', system: 'System', practice: 'Tracker', guide: 'Guide',
  'load-tests': 'Load tests', 'redis-es': 'Redis & ES', 'redis-es-guide': 'Redis & ES guide', 'redis-es-lab': 'Redis & ES lab',
};
const SECTION_GROUPS: Record<string, string> = {
  practice: 'Practice', guide: 'Practice', 'load-tests': 'Practice', 'redis-es': 'Practice', 'redis-es-guide': 'Practice', 'redis-es-lab': 'Practice', system: 'Platform',
};

const MENU_KEY = 'pp.menuOpen';
function readMenuOpen(): boolean {
  try { return localStorage.getItem(MENU_KEY) !== 'false'; } catch { return true; }
}

/**
 * Responsive app frame: dark branded sidebar (can be hidden on desktop, overlay on phones)
 * and a top bar with breadcrumb, live API health, IST clock and environment badge.
 */
@Component({
  selector: 'app-shell',
  standalone: true,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, MatSidenavModule, MatListModule, MatIconModule,
            MatButtonModule, MatTooltipModule, DatePipe, BrandLogoComponent],
  templateUrl: './shell.component.html',
  styleUrl: './shell.component.scss',
})
export class ShellComponent {
  private readonly router = inject(Router);
  private readonly api = inject(ApiService);

  readonly isHandset = isHandsetSignal();

  /** desktop: the user's choice, remembered in this browser. Phones: always starts closed. */
  private readonly desktopMenu = signal(readMenuOpen());
  private readonly phoneMenu = signal(false);
  readonly menuOpen = computed(() => this.isHandset() ? this.phoneMenu() : this.desktopMenu());

  readonly tools = toolLinks();
  readonly timezone = APP_ENV.timezone;

  readonly workspace: NavItem[] = [
    { path: '/dashboard', label: 'Overview', icon: 'space_dashboard' },
    { path: '/orders', label: 'Orders', icon: 'receipt_long' },
  ];
  readonly practice: NavItem[] = [
    { path: '/practice', label: 'Tracker', icon: 'checklist' },
    { path: '/guide', label: 'Guide', icon: 'menu_book' },
    { path: '/redis-es', label: 'Redis & ES tracker', icon: 'bolt' },
    { path: '/redis-es-guide', label: 'Redis & ES guide', icon: 'manage_search' },
    { path: '/redis-es-lab', label: 'Redis & ES lab', icon: 'science' },
    { path: '/load-tests', label: 'Load tests', icon: 'speed' },
  ];
  readonly platform: NavItem[] = [
    { path: '/system', label: 'System status', icon: 'monitor_heart' },
  ];

  /** current top-level section, for the breadcrumb */
  private readonly url = toSignal(this.router.events.pipe(
    filter((e): e is NavigationEnd => e instanceof NavigationEnd),
    map(e => e.urlAfterRedirects), startWith(this.router.url)), { initialValue: '/' });
  readonly section = computed(() => SECTION_LABELS[this.url().split(/[/?#]/)[1]] ?? 'Not found');
  readonly group = computed(() => SECTION_GROUPS[this.url().split(/[/?#]/)[1]] ?? 'Workspace');
  /** detail crumb: /orders/42 -> Orders > #42, /practice/P061 -> Tracker > P061, /redis-es/R01 -> Redis & ES > R01 */
  readonly detail = computed(() => {
    const m = this.url().match(/^\/(orders|practice|redis-es)\/([^/?#]+)/);
    if (!m) return null;
    const [, section, id] = m;
    if (section === 'orders') return { parent: 'Orders', link: '/orders', label: '#' + id };
    return { parent: SECTION_LABELS[section], link: '/' + section, label: decodeURIComponent(id).toUpperCase() };
  });

  /** API health, polled every 30 s without popping error snackbars */
  readonly health = toSignal(timer(0, 30_000).pipe(
    switchMap(() => {
      const started = performance.now();
      return this.api.ping(true).pipe(
        map((): Health => ({ state: 'up', ms: Math.round(performance.now() - started) })),
        catchError(() => of<Health>({ state: 'down' })));
    })), { initialValue: { state: 'checking' } as Health });

  /** clock in the configured zone (DatePipe default timezone = TZ) */
  readonly now = signal(new Date());

  constructor() {
    const destroyRef = inject(DestroyRef);
    timer(0, 15_000).pipe(takeUntilDestroyed(destroyRef)).subscribe(() => this.now.set(new Date()));
    this.router.events.pipe(filter(e => e instanceof NavigationEnd), takeUntilDestroyed(destroyRef)).subscribe(() => {
      if (this.isHandset()) this.phoneMenu.set(false);
    });
  }

  toggleMenu(): void { this.setMenu(!this.menuOpen()); }

  setMenu(open: boolean): void {
    if (this.isHandset()) { this.phoneMenu.set(open); return; }
    this.desktopMenu.set(open);
    try { localStorage.setItem(MENU_KEY, String(open)); } catch { /* storage blocked: just not remembered */ }
  }
}
