## What & why

<!-- What does this PR change, and why? Link the issue: Closes #123 -->

## How to test

<!-- Steps a reviewer can follow -->

## Checklist

- [ ] Branch is `feature/…`, `fix/…` or `chore/…` and targets `demo` (until the presentation 2026-12-18, then `main`)
- [ ] Commits follow Conventional Commits (`feat:`, `fix:`, `chore:`, `docs:`, `test:`, `refactor:` …)
- [ ] Written test-first (Red → Green → Refactor); new behaviour is covered by tests
- [ ] `./mvnw verify` (from the repo root) passes locally (and frontend lint/test/build if touched)
- [ ] All required checks are green: `ci`, `frontend`, `codeql`, `gitleaks`, `test-guard`, `migration-guard`
- [ ] **No check was skipped, disabled, weakened or excluded** to get green
- [ ] If this touches another member's area: that member has approved
- [ ] **No existing tests were modified, deleted or skipped** (if they were: requirement change + human approval linked below)
- [ ] No secrets, keys or real personal data committed; nothing secret reaches the frontend
- [ ] Images stay private; personal data handled per GDPR notes in `AGENTS.md`
- [ ] Docs updated (README / AGENTS.md / `.env.example`) if setup or behaviour changed

### Needs explicit human approval? (tick and explain if yes)

- [ ] New/changed dependencies
- [ ] Database schema change
- [ ] CI / build pipeline change
- [ ] Security configuration change
- [ ] Test changes (modified/removed tests): needs the `tests-change-approved` label, added by a human
- [ ] Quality gate change (thresholds, exclusions, rules, required job names)

<!-- If any box above is ticked, explain here and wait for approval before merging. -->
