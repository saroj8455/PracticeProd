import { Component, input } from '@angular/core';

/** Logo mark + "PracticeProd" wordmark. `inverse` = for dark backgrounds. */
@Component({
  selector: 'app-brand-logo',
  standalone: true,
  template: `
    <span class="brand" [class.inverse]="inverse()">
      <img src="assets/brand/logo-mark.svg" [width]="size()" [height]="size()" alt="" />
      @if (!markOnly()) {
        <span class="text">
          <span class="word">Practice<span class="accent">Prod</span></span>
          @if (tagline()) { <span class="tag">200 Prod &amp; Dev Problems</span> }
        </span>
      }
    </span>`,
  styles: [`
    .brand { display: inline-flex; align-items: center; gap: 10px; text-decoration: none; }
    .text { display: flex; flex-direction: column; line-height: 1.1; }
    .word { font-weight: 700; font-size: 17px; letter-spacing: -.02em; color: #0F172A; }
    .accent { background: linear-gradient(135deg, #818CF8, #A78BFA); -webkit-background-clip: text; background-clip: text; color: transparent; }
    .tag { font-size: 11px; color: #64748B; margin-top: 3px; letter-spacing: .01em; }
    .inverse .word { color: #FFFFFF; }
    .inverse .tag { color: #8A93AD; }
  `],
})
export class BrandLogoComponent {
  readonly size = input(34);
  readonly inverse = input(false);
  readonly markOnly = input(false);
  readonly tagline = input(true);
}
