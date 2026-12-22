import { TRACKS, parseCsv, parseGuide, parseTracker, sectionize, summarize, trackOf } from './practice';

describe('practice parsers', () => {
  it('parseCsv handles quotes, escaped quotes, commas and CRLF', () => {
    expect(parseCsv('a,"b, c","say ""hi"""\r\n1,2,3\n')).toEqual([['a', 'b, c', 'say "hi"'], ['1', '2', '3']]);
  });

  it('parseTracker skips the summary rows and reads quoted categories', () => {
    const csv = [
      'Done,1,In progress,1,Complete,1%,,,,,', ',,,,,,,,,,',
      'ID,Category,Problem,Env,Difficulty,Status,Git Branch / Repo,Before (metric),After (metric),Date Done,Notes',
      'P061,"Database, JPA & SQL",N+1 queries,Prod,Medium,Done,p061-fixed,101 queries,2 queries,2026-12-21,"JOIN FETCH, DTO"',
      'P062,"Database, JPA & SQL",JOIN FETCH + pagination,Prod,Hard,In progress,,,,,',
      'P063,"Database, JPA & SQL",MultipleBagFetchException,Dev,Medium,,,,,,',
    ].join('\n');
    const rows = parseTracker(csv);
    expect(rows.length).toBe(3);
    expect(rows[0]).toEqual(jasmine.objectContaining({ id: 'P061', category: 'Database, JPA & SQL', after: '2 queries', notes: 'JOIN FETCH, DTO' }));
    expect(rows[2].status).toBe('Not started');
    expect(summarize(rows)).toEqual({ total: 3, done: 1, inProgress: 1, percent: 33 });
  });

  it('parseGuide splits intro, categories, problems (with optional tag) and the closing note', () => {
    const md = [
      '# Guide title', '', 'Intro text', '### Practice setup (build once)', 'setup',
      '## 1. Java Code Optimization (P001–P002)', '',
      '### P001 · CSV export (Prod · Easy)', '**Symptom:** slow. **Root cause:** O(n²).',
      '### P002 · Strategy (Dev · Medium · Strategy pattern)', 'body 2',
      '## 2. Memory (P003–P003)',
      '### P003 · Leak (Prod · Hard)', 'body 3', '', '---', '', 'All done.',
    ].join('\n');
    const g = parseGuide(md);
    expect(g.title).toBe('Guide title');
    expect(g.intro).toContain('### Practice setup');
    expect(g.categories.map(c => [c.number, c.title, c.range, c.problems.length]))
      .toEqual([[1, 'Java Code Optimization', 'P001–P002', 2], [2, 'Memory', 'P003–P003', 1]]);
    expect(g.categories[0].problems[1]).toEqual(jasmine.objectContaining({ id: 'P002', env: 'Dev', difficulty: 'Medium', tag: 'Strategy pattern' }));
    expect(g.categories[1].problems[0].markdown).toBe('body 3');
    expect(g.outro).toBe('All done.');
  });

  it('unescapeMd drops markdown escapes in titles', () => {
    expect(parseGuide('## 1. A (P001–P001)\n### P001 · COUNT(\\*) is slow (Prod · Easy)\nx').categories[0].problems[0].title)
      .toBe('COUNT(*) is slow');
  });

  it('sectionize puts each inline label on its own paragraph', () => {
    expect(sectionize('**Symptom:** a. **Root cause:** b.')).toBe('**Symptom:** a.\n\n**Root cause:** b.');
  });

  it('reads the Redis & Elasticsearch track (R01, E01 ids) and ignores other ids', () => {
    const csv = ['ID,Category,Problem,Env,Difficulty,Status', 'R01,Redis,Cache,Prod,Medium,', 'E14,Elasticsearch,Bulk,Prod,Medium,Done',
                 'X01,Other,No,Prod,Easy,', 'R1,Redis,Short id,Prod,Easy,'].join('\n');
    expect(parseTracker(csv).map(r => r.id)).toEqual(['R01', 'E14']);
    const g = parseGuide(['# T', '## 1. Redis (R01–R02)', '### R01 · Cache (Prod · Medium · Cache-aside)', 'a',
                          '## 2. Elasticsearch (E01–E01)', '### E01 · Search (Prod · Hard)', 'b'].join('\n'));
    expect(g.categories.map(c => [c.title, c.range, c.problems.map(p => p.id)]))
      .toEqual([['Redis', 'R01–R02', ['R01']], ['Elasticsearch', 'E01–E01', ['E01']]]);
    expect(g.categories[0].problems[0].tag).toBe('Cache-aside');
  });

  it('trackOf picks the track from the id', () => {
    expect(trackOf('r01')).toBe(TRACKS['redis-es']);
    expect(trackOf('E14')).toBe(TRACKS['redis-es']);
    expect(trackOf('P061')).toBe(TRACKS.core);
  });
});
