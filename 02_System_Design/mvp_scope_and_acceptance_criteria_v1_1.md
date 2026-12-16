# 02 — MVP Scope & Acceptance Criteria (v1.1)

**Baseline Status:** Frozen v1.1 (Pre-Migration)

---

## 1. Included vs. Deferred Scope

| Area | Included in MVP (v1) | Explicitly Deferred (Post-MVP) |
|---|---|---|
| **Domain Pilot** | 4 departments (`WATER`, `PWD`, `SANITATION`, `LIGHTING`), 8–10 deterministic categories | Multi-district jurisdictions, hierarchical wards |
| **Intake** | Structured JSON submission, deterministic category-to-dept routing, single-transaction idempotency | Natural-language / LLM classification, file attachments (S3/MinIO) |
| **Workflow** | 8 core statuses (`REGISTERED` through `CLOSED` / terminal `REJECTED`), transfers, two-step resolution | Citizen `REOPENED` workflow, multi-level approval chains |
| **SLA Engine** | L1-only escalation (`escalation_level = 1`), `FOR UPDATE SKIP LOCKED` worker, SLA pause/resume with preserved breach history | Business-hours & holiday calendars, L2/L3 escalation ladders |
| **Notifications** | Transactional `outbox_events` persistence | External Email/SMS/Webhook relay workers, Kafka |
| **Analytics & UI** | OpenAPI/Swagger + thin demo frontend in Phase 7 | Reporting/analytics dashboards, Redis caching |

---

## 2. Measurable Engineering Acceptance Criteria (10/10 Integration Tests)

v1 is complete only when all **10** scenarios pass as automated **JUnit 5 + Testcontainers (PostgreSQL 16)** integration tests:

1. **Concurrent Assignment Race:** Two threads simultaneously assign the same case at version `v`; exactly one returns `200 OK` and one returns `409 Conflict`, with exactly 1 active row in `case_assignments`.
2. **Stale Client Version:** Submitting an assignment, transfer, or transition with `expectedVersion < currentVersion` returns `409 Conflict` (`STALE_CASE_VERSION`) without mutating DB state.
3. **Cross-Department & Cross-Citizen Isolation:**
   * A staff member (`OFFICER` or `SUPERVISOR`) from `PWD` attempting `GET`, `/assign`, or `/transition` on a `WATER` case receives `403 Forbidden`.
   * A `CITIZEN` attempting `GET` on another citizen's case receives `404 Not Found`.
4. **Mandatory Reason Guard:** Calling `/transfer`, `NEEDS_INFO`, `RESOLUTION_PROPOSED`, or `REJECTED` with a null/blank reason returns `400 Bad Request` and leaves assignment, status, and version untouched.
5. **Concurrent Idempotent Intake:** Two concurrent `POST /api/v1/grievances` requests with the same `Idempotency-Key` and identical payload produce exactly **1** row in `grievance_cases` and return the same response.
6. **Idempotency Payload Mismatch:** Reusing an existing `Idempotency-Key` with a different request payload returns `422 Unprocessable Entity` (`IDEMPOTENCY_PAYLOAD_MISMATCH`).
7. **Multi-Worker SLA Safety:** Running two concurrent `SlaEscalationOrchestrator` transactions against the same overdue `sla_tracking` row results in exactly **1** escalation flag update on `grievance_cases` and **1** `SLA_ESCALATED` audit event.
8. **Audit Completeness:** Every successful registration, assignment, transfer, action note, status transition, and escalation creates a matching row in `audit_events` with actor metadata and structured JSONB payload.
9. **Transaction Rollback Integrity:** Simulating a runtime exception after mutating `grievance_cases` but before writing `audit_events` rolls back the entire transaction—zero partial updates persisted.
10. **Role-Action Matrix Enforcement:** A `CITIZEN`, `OFFICER`, or `PLATFORM_ADMIN` attempting `RESOLVED` or `CLOSED`, or a `SUPERVISOR` attempting to impersonate citizen clarification on `NEEDS_INFO`, receives `403 Forbidden`.