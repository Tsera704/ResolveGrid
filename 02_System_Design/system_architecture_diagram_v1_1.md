# 03 — System Architecture Diagram (v1.1)

**Architecture Style:** Modular Monolith (Java 21 + Spring Boot 3 + PostgreSQL 16)  
**Baseline Status:** Frozen v1.1 (Pre-Migration)

---

## 1. High-Level Module & Orchestration Architecture

Cross-module workflows (including SLA escalation) are coordinated by a thin **`application` layer** so domain modules maintain strict, acyclic table ownership.

```mermaid
flowchart TB
    subgraph Clients["Clients"]
        C1["Citizen Client"]
        C2["Officer / Supervisor Client"]
    end

    subgraph Edge["HTTP Edge & Cross-Cutting Layer"]
        F1["JwtAuthenticationFilter\n(Identity only: sub = userId)"]
        F2["GlobalExceptionHandler\n(RFC 9457 ProblemDetail)"]
        F3["OpenAPI 3 / Bean Validation"]
    end

    subgraph AppLayer["Application Orchestration Layer (com.resolvegrid.application)"]
        O1["CaseWorkflowOrchestrator\n(@Transactional)"]
        O2["SlaEscalationOrchestrator\n(@Scheduled + @Transactional)"]
    end

    subgraph DomainModules["Domain Modules (Strict Table Ownership)"]
        IAM["identity\n(Users, Depts, Live Auth)"]
        CASE["caseops\n(Intake, Idempotency, Cases,\nAssignments, Actions)"]
        WF["workflow\n(TransitionMatrix,\nStatus History)"]
        SLA["sla\n(Deadline/Pause Math,\nSKIP LOCKED Claiming)"]
        AUD["audit\n(AuditEventWriter,\nOutboxEventWriter)"]
    end

    subgraph DB["PostgreSQL 16 (Single ACID Database)"]
        T_IAM[("users, departments,\nuser_departments")]
        T_CASE[("grievance_categories, grievance_cases,\ncase_assignments, case_actions,\nidempotency_records")]
        T_WF[("case_status_history")]
        T_SLA[("sla_tracking")]
        T_AUD[("audit_events,\noutbox_events")]
    end

    C1 & C2 --> F1 --> O1
    O1 --> F2
    O1 -->|"Coordinates"| IAM & CASE & WF & SLA & AUD
    O2 -->|"Claims SLA, flags Case, audits"| SLA & CASE & AUD
    CASE --> IAM

    IAM --> T_IAM
    CASE --> T_CASE
    WF --> T_WF
    SLA --> T_SLA
    AUD --> T_AUD
```

---

## 2. Strict Module Ownership & Dependency Rules

| Layer / Module | Package | Allowed Outgoing Dependencies | Owned Database Tables |
|---|---|---|---|
| **application** | `com.resolvegrid.application` | `identity`, `caseops`, `workflow`, `sla`, `audit` | None (owns `@Transactional` orchestration boundaries) |
| **identity** | `com.resolvegrid.identity` | None (leaf) | `users`, `departments`, `user_departments` |
| **audit** | `com.resolvegrid.audit` | None (leaf) | `audit_events`, `outbox_events` |
| **sla** | `com.resolvegrid.sla` | None (leaf) | `sla_tracking` |
| **workflow** | `com.resolvegrid.workflow` | None (leaf) | `case_status_history` |
| **caseops** | `com.resolvegrid.caseops` | `identity` | `grievance_categories`, `grievance_cases`, `case_assignments`, `case_actions`, `idempotency_records` |

* **Key Invariant:** `sla` never queries or updates `grievance_cases` directly. `SlaEscalationOrchestrator` claims overdue rows via `sla`, updates escalation flags via `caseops`, marks SLA rows breached via `sla`, and appends `audit_events` + `outbox_events` via `audit`—all inside one ACID transaction with zero external network calls while holding row locks.

---

## 3. Synchronous Mutation Request Lifecycle
1. **Authentication:** `JwtAuthenticationFilter` verifies the Bearer JWT and sets `UserPrincipal(userId)` in `SecurityContext`.
2. **Input Validation:** Controller validates DTO via Jakarta Bean Validation (`@Valid`) $\rightarrow$ `400 Bad Request` on violation.
3. **Live Authorization:** `@PreAuthorize("@caseAuth.can...(caseId, authentication)")` checks live DB role, active status, and `user_departments` membership (`404` for cross-citizen, `403` for out-of-scope staff).
4. **Atomic Transaction (`@Transactional` in `application`):**
   * Load `GrievanceCase`; verify `case.version == request.expectedVersion` (else `409 Conflict`).
   * Validate transition & reason rules via `workflow`.
   * Apply state mutation via `caseops`, update `sla`, record `case_status_history`, and append `audit_events` + `outbox_events`.
5. **Flush & Commit:** Hibernate executes `UPDATE grievance_cases SET ..., version = version + 1 WHERE id = ? AND version = ?`. If `0` rows match, `OptimisticLockingFailureException` maps to `409 Conflict` (RFC 9457).