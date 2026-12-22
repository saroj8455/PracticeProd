/**
 * Parsers for the practice reference files in docs/reference (served by Nginx at /reference/).
 * Pure functions, no Angular: easy to unit test.
 */

/**
 * A set of practice problems with its own guide and tracker file: the 200 P-problems, and the
 * Redis & Elasticsearch problems (R01–R13, E01–E14). Pages get the track from their route data.
 */
export interface Track {
  key: 'core' | 'redis-es';
  name: string;          // "Practice", "Redis & Elasticsearch"
  guideFile: ReferenceFile;
  trackerFile: ReferenceFile;
  trackerPath: string;   // tracker page; problem pages are trackerPath/:id
  guidePath: string;
  idRange: string;       // for "not found" messages
  searchHint: string;
  subtitle: string;
}

export type ReferenceFile = 'practice-tracker.csv' | 'practice-guide.md' | 'redis-es-tracker.csv' | 'redis-es-guide.md';

export const TRACKS: Record<Track['key'], Track> = {
  core: { key: 'core', name: 'Practice', guideFile: 'practice-guide.md', trackerFile: 'practice-tracker.csv',
          trackerPath: '/practice', guidePath: '/guide', idRange: 'P001 to P200', searchHint: 'Search P061, N+1, Kafka…',
          subtitle: '200 real prod & dev problems: break it, measure, fix, measure again.' },
  'redis-es': { key: 'redis-es', name: 'Redis & Elasticsearch', guideFile: 'redis-es-guide.md', trackerFile: 'redis-es-tracker.csv',
          trackerPath: '/redis-es', guidePath: '/redis-es-guide', idRange: 'R01 to R13 and E01 to E14',
          searchHint: 'Search R01, cache, autocomplete…',
          subtitle: 'Production problems solved with Redis or Elasticsearch: break it, measure, fix, measure again.' },
};

/** P061 -> core, R01 / E05 -> redis-es */
export function trackOf(id: string): Track {
  return /^[RE]\d{2}$/i.test(id.trim()) ? TRACKS['redis-es'] : TRACKS.core;
}

/** Problem ids of every track: P001–P200, R01–R99, E01–E99 */
export const PROBLEM_ID = /^(?:P\d{3}|[RE]\d{2})$/;

export type ProblemStatus = 'Not started' | 'In progress' | 'Done' | string;

/** One row of practice-tracker.csv */
export interface TrackerRow {
  id: string;            // P001, R01, E01
  category: string;
  problem: string;
  env: string;           // Prod | Dev
  difficulty: string;    // Easy | Medium | Hard
  status: ProblemStatus;
  branch: string;
  before: string;
  after: string;
  dateDone: string;
  notes: string;
}

/** One `### Pnnn · Title (Env · Difficulty[ · Tag])` section of practice-guide.md */
export interface GuideProblem {
  id: string;
  title: string;
  env: string;
  difficulty: string;
  tag: string | null;    // e.g. "Saga", "Security"
  category: string;
  markdown: string;      // body, without the heading
}

export interface GuideCategory {
  number: number;
  title: string;         // "Java Code Optimization"
  range: string;         // "P001–P020"
  problems: GuideProblem[];
}

export interface Guide {
  title: string;
  intro: string;         // markdown before the first category
  outro: string;         // markdown after the last problem's "---"
  categories: GuideCategory[];
}

/** RFC 4180-ish CSV: quoted fields, "" escapes, commas and newlines inside quotes, CRLF or LF. */
export function parseCsv(text: string): string[][] {
  const rows: string[][] = [];
  let row: string[] = [];
  let field = '';
  let quoted = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (quoted) {
      if (c === '"' && text[i + 1] === '"') { field += '"'; i++; }
      else if (c === '"') quoted = false;
      else field += c;
    } else if (c === '"') quoted = true;
    else if (c === ',') { row.push(field); field = ''; }
    else if (c === '\n' || c === '\r') {
      if (c === '\r' && text[i + 1] === '\n') i++;
      row.push(field); rows.push(row); row = []; field = '';
    } else field += c;
  }
  if (field !== '' || row.length) { row.push(field); rows.push(row); }
  return rows;
}

/** Finds the header row (first cell "ID"), so the summary rows above it are ignored. */
export function parseTracker(text: string): TrackerRow[] {
  const rows = parseCsv(text.replace(/^﻿/, ''));
  const header = rows.findIndex(r => r[0]?.trim() === 'ID');
  if (header < 0) return [];
  return rows.slice(header + 1)
    .filter(r => PROBLEM_ID.test(r[0]?.trim() ?? ''))
    .map(r => {
      const c = (i: number) => (r[i] ?? '').trim();
      return { id: c(0), category: c(1), problem: c(2), env: c(3), difficulty: c(4), status: c(5) || 'Not started',
               branch: c(6), before: c(7), after: c(8), dateDone: c(9), notes: c(10) };
    });
}

export interface TrackerSummary { total: number; done: number; inProgress: number; percent: number; }

export function summarize(rows: TrackerRow[]): TrackerSummary {
  const done = rows.filter(r => isDone(r.status)).length;
  const inProgress = rows.filter(r => statusKey(r.status) === 'in-progress').length;
  return { total: rows.length, done, inProgress, percent: rows.length ? Math.round((done / rows.length) * 100) : 0 };
}

/** CSS-friendly key: 'Not started' -> 'not-started' */
export function statusKey(status: string): string {
  return status.trim().toLowerCase().replace(/\s+/g, '-') || 'not-started';
}

export function isDone(status: string): boolean { return statusKey(status) === 'done'; }

const CATEGORY = /^## (\d+)\. (.+?)\s*\(((?:P\d{3}|[RE]\d{2}).(?:P\d{3}|[RE]\d{2}))\)\s*$/;
const PROBLEM = /^### (P\d{3}|[RE]\d{2}) · (.+) \((Prod|Dev) · (Easy|Medium|Hard)(?: · (.+))?\)\s*$/;

/** Splits a guide into intro, categories with their problems, and the closing note. */
export function parseGuide(text: string): Guide {
  const lines = text.replace(/\r\n?/g, '\n').split('\n');
  const guide: Guide = { title: '', intro: '', outro: '', categories: [] };
  const intro: string[] = [];
  let body: string[] = intro;
  let current: GuideProblem | null = null;

  const close = () => {
    if (!current) return;
    const md = body.join('\n');
    // a trailing "---" ends the last problem; whatever follows it is the guide's closing note
    const hr = md.search(/\n---\n/);
    if (hr >= 0 && current === guide.categories.at(-1)?.problems.at(-1)) {
      guide.outro = md.slice(hr + 5).trim();
      current.markdown = md.slice(0, hr).trim();
    } else current.markdown = md.trim();
  };

  for (const line of lines) {
    if (!guide.title && line.startsWith('# ')) { guide.title = line.slice(2).trim(); continue; }
    const cat = CATEGORY.exec(line);
    if (cat) {
      close(); current = null; body = [];
      guide.categories.push({ number: +cat[1], title: cat[2], range: cat[3], problems: [] });
      continue;
    }
    const p = PROBLEM.exec(line);
    const category = guide.categories.at(-1);
    if (p && category) {
      close();
      current = { id: p[1], title: unescapeMd(p[2]), env: p[3], difficulty: p[4], tag: p[5] ?? null, category: category.title, markdown: '' };
      category.problems.push(current);
      body = [];
      continue;
    }
    body.push(line);
  }
  close();
  guide.intro = intro.join('\n').trim();
  return guide;
}

/** Headings are shown as plain text: drop Markdown backslash escapes like COUNT(\*). */
export function unescapeMd(text: string): string {
  return text.replace(/\\([\\`*_{}\[\]()#+\-.!|<>])/g, '$1');
}

/**
 * The guide writes Symptom / Root cause / Fix / Verify / Practice inline in one paragraph.
 * Put each label on its own paragraph so the problem page reads as clear sections.
 */
export function sectionize(markdown: string): string {
  return markdown.replace(/ \*\*(Root cause|Fix|Verify|Practice|Symptom):\*\*/g, '\n\n**$1:**');
}
