# 01 — Project Overview: ResolveGrid

## 1. Executive Summary
**ResolveGrid** is an operations-first **Grievance Operations & Case Management Platform** built as a Java Backend SDE portfolio project. Rather than stopping at a simple complaint submission form, ResolveGrid models the full administrative lifecycle of a civic grievance—enforcing state-machine invariants, concurrency control, idempotent intake, resource-level security, SLA deadline tracking, and immutable audit trails.

* **Pilot Domain:** Naya Nagar District (fictional Indian municipal district).
* **Pilot Departments:** Water Supply (`WATER`), Public Works (`PWD`), Sanitation (`SANITATION`), Street Lighting (`LIGHTING`).
* **Primary Users:** Department Supervisors, Case Officers, Citizens, and Platform Admins.

---

## 2. The Core Engineering Problem
Most public grievance portals behave like digital drop-boxes. Real-world failures happen *after* intake:
* Two supervisors assign the same case simultaneously and silently overwrite each other.
* Network retries from citizen clients create duplicate cases.
* Cases bounce between departments without mandatory justification or audit trails.
* Overdue cases sit unattended because background SLA jobs either don't exist or double-escalate across multiple instances.
* Role-only authorization (`ROLE_OFFICER`) leaks cases across departments.

ResolveGrid solves these directly at the backend and database layers.

---

## 3. Architecture & Tech Stack
* **Architecture:** Modular Monolith with strict table ownership (`identity`, `caseops`, `workflow`, `sla`, `audit`) coordinated by a thin `application` orchestration layer.
* **Language & Framework:** Java 21 + Spring Boot 3.x (Spring Security 6, Spring Data JPA, Jakarta Bean Validation).
* **Database & Migrations:** PostgreSQL 16+ with Flyway (`ddl-auto=validate`).
* **API Standard:** RESTful JSON API with **RFC 9457** (`ProblemDetail`) standardized errors and OpenAPI 3 docs.
* **Testing & Runtime:** JUnit 5, Mockito, **Testcontainers (PostgreSQL)**, Docker.

---

## 4. Key Backend Invariants (v1.1 Frozen)
1. **Concurrency Control:** JPA `@Version` + mandatory client `expectedVersion` $\rightarrow$ `409 Conflict` on stale or racing updates.
2. **Single Active Assignment:** Enforced at the PostgreSQL level via partial unique index (`WHERE is_active = TRUE`).
3. **Single-Transaction Idempotency:** `INSERT ... ON CONFLICT (idempotency_key, user_id) DO NOTHING` + SHA-256 request hash verification (`422` on payload mismatch).
4. **Multi-Instance SLA Safety:** `SELECT ... FOR UPDATE SKIP LOCKED` batch claiming; L1-only escalation in v1; permanent breach history preserved even when SLA clock is `PAUSED`.
5. **Zero-Trust Resource Authorization:** Live DB-backed role/department checks (`404` for cross-citizen access, `403` for out-of-scope staff, `401` for unauthenticated).
6. **Atomic Audit & Outbox:** Every state mutation writes `audit_events` and `outbox_events` in the exact same `@Transactional` boundary.

---

## 5. Development Roadmap
| Phase | Focus | Key Deliverable |
|---|---|---|
| **Phase 1** | Product Spec & Blueprint Freeze | 7 design artefacts + v1.1 reconciliation *(Completed)* |
| **Phase 2** | Spring Boot 3 & PostgreSQL Setup | Project scaffold, Docker Compose, Flyway `V1` & `V2` |
| **Phase 3** | Core Case Operations | Intake, idempotency, assignments, transfers, state machine |
| **Phase 4** | Security & Concurrency | JWT auth, `@PreAuthorize`, optimistic locking, audit trail |
| **Phase 5** | SLA & Escalation Engine | Pause/resume math, `SKIP LOCKED` escalation worker |
| **Phase 6** | Verification & Readiness | All 10 Testcontainers integration tests, OpenAPI, README |
| **Phase 7** | Demo Frontend & Polish | Thin operations dashboard + citizen tracking UI |

---

## 6. Definition of Done (MVP v1)
MVP v1 is complete only when all **10 engineering acceptance criteria** (concurrent assignment race, stale version `409`, cross-department `403`, mandatory reason `400`, concurrent idempotent intake, idempotency hash mismatch `422`, multi-worker SLA `SKIP LOCKED`, audit completeness, transaction rollback integrity, and role-action matrix enforcement) pass automatically via Testcontainers against PostgreSQL.