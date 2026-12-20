import { Directive, ElementRef, effect, inject, input } from '@angular/core';
import { MatTooltip } from '@angular/material/tooltip';

/**
 * Material tooltip for text that may be cut off with "…": <div class="text-truncate" [appEllipsisTooltip]="name">.
 * It only opens when the text really is truncated, so fully visible text doesn't get a pointless popup.
 * For extra information that isn't on screen at all, use plain [matTooltip].
 */
@Directive({
  selector: '[appEllipsisTooltip]',
  standalone: true,
  hostDirectives: [MatTooltip],
  // bound at creation, so these run before MatTooltip's own pointer listeners (added after view init)
  host: { '(mouseenter)': 'update()', '(touchstart)': 'update()' },
})
export class EllipsisTooltipDirective {
  readonly appEllipsisTooltip = input.required<string>();

  private readonly el = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  private readonly tooltip = inject(MatTooltip);

  constructor() {
    effect(() => { this.tooltip.message = this.appEllipsisTooltip(); });
  }

  update(): void {
    this.tooltip.disabled = this.el.scrollWidth <= this.el.clientWidth;
  }
}
