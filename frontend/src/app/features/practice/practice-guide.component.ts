import { Component, ElementRef, computed, effect, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { BehaviorSubject, catchError, of, switchMap, tap } from 'rxjs';
import { PracticeStore } from '../../core/practice.store';
import { Guide, GuideCategory, TRACKS, Track, sectionize } from '../../core/practice';
import { errorMessage } from '../../core/error.interceptor';
import { isHandsetSignal } from '../../core/layout';
import { PageHeaderComponent } from '../../shared/page-header.component';
import { EllipsisTooltipDirective } from '../../shared/ellipsis-tooltip.directive';
import { MarkdownComponent } from '../../shared/markdown.component';
import { StatusChipComponent } from '../../shared/status-chip.component';

/**
 * /guide and /redis-es/guide: a whole guide (docs/reference/practice-guide.md or redis-es-guide.md) with a table of contents.
 * Problems are rendered as separate blocks with ids, so /guide#P061 deep-links to one problem.
 * The page scrolls inside mat-sidenav-content (not window), so fragments are scrolled into view by hand.
 */
@Component({
  selector: 'app-practice-guide',
  standalone: true,
  imports: [MatCardModule, MatIconModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatSelectModule,
            RouterLink, PageHeaderComponent, MarkdownComponent, StatusChipComponent, EllipsisTooltipDirective],
  templateUrl: './practice-guide.component.html',
  styleUrl: './practice-guide.component.scss',
})
export class PracticeGuideComponent {
  private readonly store = inject(PracticeStore);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly host = inject(ElementRef<HTMLElement>);

  readonly track: Track = TRACKS[this.route.snapshot.data['track'] as Track['key']] ?? TRACKS.core;
  readonly isHandset = isHandsetSignal();
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly search = signal('');
  readonly sectionize = sectionize;
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  readonly guide = toSignal(this.reload$.pipe(
    tap(() => { this.loading.set(true); this.error.set(null); }),
    switchMap(() => this.store.guide(this.track).pipe(catchError((e: HttpErrorResponse) => {
      this.error.set(errorMessage(e)); return of<Guide | null>(null);
    }))),
    tap(() => this.loading.set(false))), { initialValue: null });

  readonly fragment = toSignal(this.route.fragment, { initialValue: null });
  readonly problemCount = computed(() => this.guide()?.categories.reduce((n, c) => n + c.problems.length, 0) ?? 0);

  /** table of contents, filtered by the search box (id or title) */
  readonly toc = computed<GuideCategory[]>(() => {
    const q = this.search().trim().toLowerCase();
    const cats = this.guide()?.categories ?? [];
    if (!q) return cats;
    return cats.map(c => ({ ...c, problems: c.problems.filter(p => p.id.toLowerCase().includes(q) || p.title.toLowerCase().includes(q)) }))
               .filter(c => c.problems.length);
  });

  constructor() {
    // scroll to #P061 / #cat-4 once the guide is rendered, and on every fragment change
    effect(() => {
      const id = this.fragment();
      if (!id || !this.guide()) return;
      setTimeout(() => {
        const root: HTMLElement = this.host.nativeElement;
        root.querySelector(`[id="${CSS.escape(id)}"]`)?.scrollIntoView({ block: 'start', behavior: 'smooth' });
        // keep the active entry visible in the sticky table of contents (scroll only the TOC box)
        const toc = root.querySelector<HTMLElement>('aside.toc');
        const item = toc?.querySelector<HTMLElement>('.toc-item.active');
        if (toc && item) toc.scrollTop = item.offsetTop - toc.clientHeight / 3;
      });
    });
  }

  jump(id: string): void { this.router.navigate([], { relativeTo: this.route, fragment: id }); }

  retry(): void { this.store.reset(); this.reload$.next(); }
}
