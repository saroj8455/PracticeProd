# CLAUDE.md

@AGENT.md
@memory.md

## Claude-specific notes
- At the start of a session: the two files above are loaded. Go to `memory.md` → **Next step** and confirm it with the user
  before doing anything big.
- At the end of every completed step: update `memory.md` (Current state, Next step, a new line in the Session log),
  and tick the box in `docs/04-build-plan.md`. Do this before the context gets long, so a new session can continue.
- Keep answers short. The user prefers concise replies.
- When a problem is finished: update its row in `docs/reference/practice-tracker.csv`
  (Status, Git Branch, Before, After, Date Done, Notes) and recount the summary in row 1 (Done / In progress / Complete %).
- Shell: Windows. Bash tool = Git Bash; use `./mvnw`; Docker Desktop is already running.
