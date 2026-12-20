import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';

@Component({
  selector: 'app-not-found',
  standalone: true,
  imports: [RouterLink, MatButtonModule, MatIconModule],
  template: `
    <div class="text-center py-5">
      <mat-icon class="big">search_off</mat-icon>
      <h1 class="mat-headline-small">Page not found</h1>
      <a mat-flat-button color="primary" routerLink="/dashboard">Go to dashboard</a>
    </div>`,
  styles: [`.big { font-size: 64px; width: 64px; height: 64px; color: rgba(0,0,0,.4); }`],
})
export class NotFoundComponent {}
