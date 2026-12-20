# 05 · Per-Problem Workflow

Use the same steps for every problem (P001–P200).

## Branches

```
main (base project, always green)
 └── pNNN-<slug>-broken     # commit 1: reproduce the bug + test/k6 script that shows it
      └── pNNN-<slug>-fixed # commit 2: the fix; the same test now passes and the numbers improve
```

- `<slug>` = short kebab-case from the problem title, e.g. `p061-n-plus-one`, `p041-stock-negative`.
- Branch `-broken` **from `main`**, branch `-fixed` **from `-broken`**, so `git diff pNNN-…-broken pNNN-…-fixed` shows only the fix.
- Do **not** merge problem branches into `main`. `main` stays clean. If a fix is something the base project should have (for example a shared utility), add it to `main` in a separate commit.
- Commit messages: `P061 broken: N+1 queries on order list` / `P061 fixed: EntityGraph, 101 -> 1 queries`.

## Steps

1. **Read** the problem in `docs/reference/practice-guide.md` (search for `### P061`).
2. **Branch** `pNNN-<slug>-broken` from `main`.
3. **Build the broken version** in `backend/src/main/java/com/practiceprod/problems/pNNN/`
   (frontend problems: `frontend/src/app/problems/pNNN/`). Endpoints at `/api/problems/pNNN/...`.
4. **Write the proof**: a JUnit/Testcontainers test, k6 script `load-tests/pNNN.js`, or SQL `EXPLAIN` notes.
5. **Measure "before"** and write the number down.
6. Commit → branch `pNNN-<slug>-fixed`.
7. **Apply the fix**, rerun the same proof, and **measure "after"**.
8. Commit, then add `docs/problems/pNNN.md` (template below).
9. **Update the tracker** row in `docs/reference/practice-tracker.csv`: Status=Done, Git Branch, Before, After, Date, Notes.
10. **Update `memory.md`**: last completed problem, next problem.

## `docs/problems/pNNN.md` template

```markdown
# PNNN · <title>  (Env · Difficulty)
Branches: pNNN-<slug>-broken → pNNN-<slug>-fixed

## Symptom
## Root cause
## How I reproduced it (data volume, load, command)
## Fix (key diff)
## Numbers
| Metric | Before | After |
|---|---|---|
## Interview story (60–90 s)
1. What users saw … 2. How I found it … 3. What I changed … 4. Result … 5. Prevention …
```

## Definition of done (per problem)
- [ ] Broken and fixed branches both exist and build
- [ ] The proof (test or k6) fails or is slow on broken and passes or is fast on fixed
- [ ] Before/after numbers recorded in the tracker and in `docs/problems/pNNN.md`
- [ ] `memory.md` updated
