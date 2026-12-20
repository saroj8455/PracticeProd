import { Routes } from '@angular/router';

// Every page is lazy-loaded, so the initial bundle stays small (P194).
export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
  { path: 'dashboard', title: 'Dashboard · PracticeProd',
    loadComponent: () => import('./features/dashboard/dashboard.component').then(m => m.DashboardComponent) },
  { path: 'orders', title: 'Orders · PracticeProd',
    loadComponent: () => import('./features/orders/order-list.component').then(m => m.OrderListComponent) },
  { path: 'orders/:id', title: 'Order · PracticeProd',
    loadComponent: () => import('./features/orders/order-detail.component').then(m => m.OrderDetailComponent) },
  { path: 'system', title: 'System · PracticeProd',
    loadComponent: () => import('./features/system/system.component').then(m => m.SystemComponent) },
  { path: '**', title: 'Not found · PracticeProd',
    loadComponent: () => import('./features/not-found/not-found.component').then(m => m.NotFoundComponent) },
];
