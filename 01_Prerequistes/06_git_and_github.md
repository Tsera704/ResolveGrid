# 06. Git & GitHub Workflow

> **ResolveGrid Context:** Recruiters and interviewers inspect your Git commit history. Clean, atomic commits and a clear branch structure signal professional engineering habits.

---

## 1. Essential Daily Commands
```bash
git status                    # See modified and untracked files
git diff                      # Inspect unstaged line-by-line changes
git add <file>                # Stage specific files (avoid blind `git add .` when debugging)
git commit -m "type: message" # Create an atomic commit
git log --oneline -n 10       # Review recent history
```

## 2. Branching Strategy (Feature Branches)
Never push half-finished experiments directly to `main`. Keep `main` always buildable and passing tests.
```bash
git checkout -b feat/flyway-v1-schema
# ... work, test, commit ...
git push -u origin feat/flyway-v1-schema
# Open a Pull Request on GitHub -> review -> merge to main
```

## 3. Conventional Commit Messages
Use clear prefixes so your history reads like a changelog:
* `docs:` — PRD, architecture, ER diagram, README updates (`docs: add ResolveGrid v1.1 blueprint`)
* `feat:` — new feature (`feat: implement idempotent grievance submission`)
* `fix:` — bug fix (`fix: preserve SLA breach timestamp when pausing`)
* `test:` — unit or Testcontainers integration tests (`test: add concurrent assignment race test`)
* `refactor:` — code restructuring without behavior change
* `chore:` — Maven dependencies, Docker config, `.gitignore`

## 4. Must-Have `.gitignore` Entries (Java / Spring Boot)
Never commit build artifacts, IDE metadata, or secrets:
```gitignore
target/
build/
.idea/
*.iml
.vscode/
.env
application-local.yml
*.log
```

## 5. Safe Undo Commands
* Discard unstaged edits in a file: `git restore <file>`
* Unstage a file (keep edits): `git restore --staged <file>`
* Fix a typo in the last local commit message: `git commit --amend -m "new message"`
* Undo a pushed commit safely (without rewriting history): `git revert <commit-hash>`

## 6. Quick Self-Check Before Coding
- [ ] Is `.gitignore` configured before your first `git commit`?
- [ ] Are secrets (`JWT_SECRET`, DB passwords) excluded from Git?
- [ ] Do you create a new branch for each milestone/feature?