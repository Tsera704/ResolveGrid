# 07 — Engineering Decision Records (ADRs v1.1)

**Baseline Status:** Frozen v1.1 (Pre-Migration)

---

## ADR-001: Optimistic Locking with Client-Supplied `expectedVersion`
* **Context:** Concurrent supervisor updates to the same case can silently overwrite one another if services simply load the latest row and save.
* **Decision:** Combine JPA `@Version` on `GrievanceCase` with a mandatory `expectedVersion` field on all state-mutating DTOs. Always mutate a column on `grievance_cases` (e.g., `current_assignee_id`, `status`, `department_id`) during assignments/transfers so Hibernate reliably increments `version`. Adding non-stateful investigation notes (`case_actions`) does **not** increment `version`.
* **Failure Mapping:** Both explicit version mismatch and `ObjectOptimisticLockingFailureException` return `409 Conflict` (`STALE_CASE_VERSION`).

---

## ADR-002: Single-Transaction Database-Arbitrated Idempotency
* **Context:** Client retries on `POST /api/v1/grievances` after network timeouts can create duplicate cases. Separate `REQUIRES_NEW` claim transactions risk leaving orphaned `IN_PROGRESS` rows if a process crashes mid-flight.
* **Decision:** Execute idempotency inside **one ACID transaction** using `UNIQUE (idempotency_key, user_id)` and:
  ```sql
  INSERT INTO idempotency_records (idempotency_key, user_id, request_hash, expires_at)
  VALUES (:key, :userId, :hash, NOW() + INTERVAL '24 hours')
  ON CONFLICT (idempotency_key, user_id) DO NOTHING
  RETURNING id;
  ```
  Under PostgreSQL `READ COMMITTED`, a competing concurrent request blocks at the unique index until the first transaction commits or rolls back. If the first commits, the second reads the completed row, verifies `request_hash` (`422` on mismatch), and replays the cached response. If the first rolls back, its insert rolls back too, letting the retry claim the key cleanly.

---

## ADR-003: Application-Orchestrated `FOR UPDATE SKIP LOCKED` SLA Worker
* **Context:** Plain `@Scheduled` jobs duplicate work across multi-instance deployments; letting the `sla` module update `grievance_cases` directly breaks modular monolith table ownership.
* **Decision:** `sla` exposes `claimOverdueBatch(50)` using `FOR UPDATE SKIP LOCKED` on `sla_tracking` (`WHERE sla_status = 'PENDING' AND is_breached = FALSE AND deadline < NOW()`). `SlaEscalationOrchestrator` in the `application` layer coordinates the single `@Transactional` batch—updating `grievance_cases` via `caseops`, marking `sla_tracking` breached via `sla`, and writing `audit_events` + `outbox_events` via `audit`. Zero external network calls occur while holding DB locks.

---

## ADR-004: Live DB-Backed Resource Authorization & Error Policy
* **Context:** Role-only checks allow horizontal privilege escalation across departments; trusting long-lived JWT department claims creates stale-permission windows.
* **Decision:** JWTs carry only identity (`sub = userId`). `@EnableMethodSecurity` delegates to action-specific predicates in `CaseAuthorizationService` (`canView`, `canAssign`, `canTransfer`, `canTransition`, `canAddAction`) backed by live PostgreSQL role and `user_departments` lookups. `PLATFORM_ADMIN` has no implicit case operational rights. Cross-citizen access returns `404`; out-of-scope staff access returns `403`; unauthenticated requests return `401`. List endpoints enforce scope in SQL `WHERE` clauses.

---

## ADR-005: Append-Only Audit Log & Transactional Outbox
* **Context:** Compliance requires an immutable trail of all state changes, and external notifications cannot be sent inside DB transactions without risking inconsistency on rollback or crash.
* **Decision:** Write `audit_events` (JSONB before/after diffs) and `outbox_events` (`status = 'PENDING'`) in the exact same `@Transactional` boundary as every business mutation. No `UPDATE` or `DELETE` operations are exposed on `audit_events`.

---

## ADR-006: Atomic Sequence-Based Reference Numbers
* **Context:** Generating `RG-YYYY-XXXXXX` via `COUNT(*) + 1` causes race conditions and duplicate key failures under concurrent submissions.
* **Decision:** Allocate sequence numbers via PostgreSQL `nextval('grievance_case_ref_seq')`. Rolled-back submissions may leave numeric gaps, which is an intentional trade-off for zero lock contention.