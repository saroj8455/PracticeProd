import { Component, input } from '@angular/core';

/** Consistent page heading: eyebrow, title, subtitle and an actions slot on the right. */
@Component({
  selector: 'app-page-header',
  standalone: true,
  template: `
    <header class="d-flex flex-wrap align-items-end justify-content-between gap-3 mb-4">
      <div class="min-w-0">
        @if (eyebrow()) { <div class="pp-eyebrow">{{ eyebrow() }}</div> }
        <h1 class="pp-title">{{ title() }}</h1>
        @if (subtitle()) { <p class="pp-subtitle">{{ subtitle() }}</p> }
      </div>
      <div class="d-flex align-items-center gap-2 flex-wrap"><ng-content /></div>
    </header>`,
  styles: [`.min-w-0 { min-width: 0; }`],
})
export class PageHeaderComponent {
  readonly eyebrow = input<string>('');
  readonly title = input.required<string>();
  readonly subtitle = input<string | null>('');
}
