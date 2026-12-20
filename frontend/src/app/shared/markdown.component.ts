import { Component, computed, input } from '@angular/core';
import { marked } from 'marked';

/**
 * Renders trusted repo Markdown (docs/reference) with `marked` (GFM).
 * [innerHTML] still goes through Angular's sanitizer, so scripts/handlers can't run even if a file had them.
 * Styles live in styles.scss (.pp-md) because innerHTML content isn't reached by component styles.
 */
@Component({
  selector: 'app-markdown',
  standalone: true,
  template: `<div class="pp-md" [innerHTML]="html()"></div>`,
})
export class MarkdownComponent {
  readonly markdown = input.required<string>();
  readonly html = computed(() => marked.parse(this.markdown(), { async: false, gfm: true }) as string);
}
