import { convertToParamMap } from '@angular/router';
import { TrackerRow } from '../../core/practice';
import { applyFilter, toFilter } from './practice-tracker.component';

const row = (id: string, category: string, difficulty: string, status: string, problem = 'x'): TrackerRow =>
  ({ id, category, problem, env: 'Prod', difficulty, status, branch: '', before: '', after: '', dateDone: '', notes: '' });

describe('practice tracker filter', () => {
  const rows = [row('P001', 'Java', 'Easy', 'Done', 'CSV export'), row('P061', 'Database', 'Medium', 'Not started', 'N+1 queries'),
                row('P062', 'Database', 'Hard', 'In progress')];

  it('reads the filter from the query string', () => {
    expect(toFilter(convertToParamMap({ q: ' n+1 ', status: 'Done', junk: 'x' })))
      .toEqual({ q: 'n+1', category: '', difficulty: '', env: '', status: 'Done' });
  });

  it('combines search, category, difficulty and status', () => {
    const f = { q: '', category: '', difficulty: '', env: '', status: '' };
    expect(applyFilter(rows, { ...f, q: 'n+1' }).map(r => r.id)).toEqual(['P061']);
    expect(applyFilter(rows, { ...f, q: 'p06' }).map(r => r.id)).toEqual(['P061', 'P062']);
    expect(applyFilter(rows, { ...f, category: 'Database', difficulty: 'Hard' }).map(r => r.id)).toEqual(['P062']);
    expect(applyFilter(rows, { ...f, status: 'in progress' }).map(r => r.id)).toEqual(['P062']);
  });
});
