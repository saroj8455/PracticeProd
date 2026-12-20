import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatCardModule } from '@angular/material/card';

@Component({
  selector: 'app-not-found',
  standalone: true,
  imports: [RouterLink, MatButtonModule, MatIconModule, MatCardModule],
  template: `
    <mat-card class="pp-card wrap mx-auto mt-4"><mat-card-content class="text-center p-5">
      <img src="assets/brand/logo-mark.svg" width="56" height="56" alt="" class="mb-4" />
      <div class="code">404</div>
      <h1 class="pp-title mb-2">This page doesn't exist</h1>
      <p class="text-muted-pp mb-4">The link may be broken, or the page may have moved.</p>
      <div class="d-flex justify-content-center gap-2 flex-wrap">
        <a mat-flat-button color="primary" routerLink="/dashboard"><mat-icon>space_dashboard</mat-icon> Go to overview</a>
        <a mat-stroked-button routerLink="/orders"><mat-icon>receipt_long</mat-icon> Orders</a>
      </div>
    </mat-card-content></mat-card>`,
  styles: [`
    .wrap { max-width: 560px; }
    .code { font-size: 64px; font-weight: 800; letter-spacing: -.04em; line-height: 1;
            background: var(--pp-gradient); -webkit-background-clip: text; background-clip: text; color: transparent; margin-bottom: 8px; }
  `],
})
export class NotFoundComponent {}
