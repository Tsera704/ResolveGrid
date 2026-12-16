# 01 — Product Requirements Document (PRD v1.1)

**Project:** ResolveGrid — Intelligent Grievance Operations & Case Management System  
**Pilot Scope:** Naya Nagar District (Fictional Civic Pilot)  
**Baseline Status:** Frozen v1.1 (Pre-Migration)

---

## 1. Problem Statement
Public grievance portals typically operate as write-only intake drop-boxes: a citizen submits a complaint, receives a tracking number, and the case disappears into an opaque administrative queue. Real operational failures occur *after* intake:
* Cases bounce between departments without mandatory justification.
* Concurrent supervisor updates silently overwrite officer assignments.
* Network retries on mobile/web clients create duplicate grievance tickets.
* SLA deadlines pass without deterministic escalation or auditability.
* Unauthorized staff access or mutate cases outside their department scope.

**ResolveGrid** is an operations-first case management backend that guarantees every registered grievance has a single active owner, a validated lifecycle, a tracked SLA deadline, resource-level access control, and an immutable audit trail.

---

## 2. Pilot Domain: Naya Nagar District
| Department | Code | Sample Categories | Default SLA | Escalation Target |
|---|---|---|---|---|
| **Water Supply** | `WATER` | Pipeline Leak, No Water Supply, Contaminated Water | 24h – 48h | Dept Supervisor |
| **Public Works** | `PWD` | Pothole / Road Damage, Broken Footpath, Drainage Block | 72h | Dept Supervisor |
| **Sanitation** | `SANITATION` | Garbage Overflow, Dead Animal Removal, Public Toilet | 24h | Dept Supervisor |
| **Street Lighting** | `LIGHTING` | Non-Functional Streetlight, Exposed Wiring | 48h | Dept Supervisor |

---

## 3. Target Users & Role Boundaries
| Role | Primary Responsibilities | Data Visibility Scope |
|---|---|---|
| **Citizen (`CITIZEN`)** | Submit grievances, provide requested clarification (`NEEDS_INFO`), track progress | Own submitted cases only (`404` on other citizens' cases) |
| **Case Officer (`OFFICER`)** | Investigate assigned cases, log actions, request info, propose resolution | Assigned cases within own department(s) |
| **Department Supervisor (`SUPERVISOR`)** | Triage queue, assign/reassign officers, transfer cases, approve/reject resolutions, handle escalations | All cases within own department(s) |
| **Platform Admin (`PLATFORM_ADMIN`)** | Manage departments, categories, SLA rules, and staff role/department mappings | Configuration only—**no** implicit operational case investigation/mutation rights |

---

## 4. Core Use Cases
* **UC-01 Idempotent Grievance Intake:** Citizen submits a structured grievance with an `Idempotency-Key`. System validates input, deterministically routes to the responsible department via category rules, allocates `RG-YYYY-XXXXXX` via database sequence, starts the SLA timer, creates the case in `REGISTERED`, and logs `CASE_REGISTERED`.
* **UC-02 Concurrency-Safe Assignment:** Supervisor assigns a case to an officer in their department, supplying `expectedVersion`. System deactivates any prior active assignment, inserts a new active assignment, updates `current_assignee_id`, transitions `REGISTERED -> UNDER_REVIEW`, increments version, and writes an audit event.
* **UC-03 Investigation & Action Logging:** Assigned officer moves case to `IN_PROGRESS` and logs chronological investigation notes (`case_actions`). Adding a note logs an audit event without incrementing the case's optimistic-lock `version`.
* **UC-04 Clarification Loop (SLA Pause/Resume):** Assigned officer moves case to `NEEDS_INFO` with a mandatory question, pausing the SLA clock. Citizen submits clarification, moving case back to `IN_PROGRESS` and shifting the SLA deadline forward by the paused duration while preserving any prior breach history.
* **UC-05 Inter-Department Transfer:** Supervisor transfers a misrouted case to another department with a mandatory reason. Active assignment is cleared, status resets to `REGISTERED` under the new department, and status history + audit events are recorded.
* **UC-06 Two-Step Resolution & Closure:** Officer submits `RESOLUTION_PROPOSED` with a mandatory resolution summary (pausing SLA). Supervisor either approves (`RESOLVED` $\rightarrow$ `CLOSED`, completing SLA) or rejects back to `IN_PROGRESS` with a mandatory reason.
* **UC-07 Terminal Rejection:** Supervisor rejects an invalid `REGISTERED` or `UNDER_REVIEW` case with a mandatory reason. `REJECTED` is strictly terminal in v1.
* **UC-08 Automated Overdue Escalation:** Background worker claims overdue `PENDING` SLA rows (`FOR UPDATE SKIP LOCKED`), sets `is_escalated = TRUE` (`escalation_level = 1`) on the case without altering workflow `status`, marks SLA breach timestamps, and writes `audit_events` + `outbox_events` atomically.

---

## 5. Functional Requirements
* **FR-1:** Every grievance receives a unique `reference_number` (`RG-YYYY-XXXXXX`) allocated atomically via PostgreSQL sequence `grievance_case_ref_seq`.
* **FR-2:** Every state-mutating command validates the transition matrix, live DB-backed role + resource permissions, mandatory reason rules, and `expectedVersion`.
* **FR-3:** A case may have **at most one** active officer assignment at any moment, enforced at the database level.
* **FR-4:** Escalation is orthogonal to workflow status (`is_escalated`, `escalation_level`) and never overwrites `status`.
* **FR-5:** All significant mutations append immutable records to `audit_events` and `outbox_events` within the same ACID transaction.
* **FR-6:** List/search endpoints enforce role and department visibility inside SQL `WHERE` clauses, never in-memory.

---

## 6. Non-Functional Requirements
* **NFR-1 Atomicity:** Zero partial state across case, assignment, history, SLA, audit, and outbox tables on any failure.
* **NFR-2 Concurrency Safety:** Zero lost updates under concurrent writes; zero duplicate escalations across multi-instance workers; zero duplicate cases on concurrent idempotent retries.
* **NFR-3 Security:** Stateless JWT carrying user identity only (`sub = userId`); live DB-backed role/department checks on sensitive operations; BCrypt password hashing; strict HTTP error separation (`401` / `403` / `404`).
* **NFR-4 API Standards:** RFC 9457 (`ProblemDetail`, `application/problem+json`) for all errors; OpenAPI 3 documentation; deterministic Flyway migrations.
* **NFR-5 Performance Target (To Be Validated):** Target `p95 < 150 ms` for core read/write endpoints, to be benchmarked post-MVP using k6 against a documented dataset (e.g., 50,000 cases, 20 concurrent virtual users) on local Docker hardware.