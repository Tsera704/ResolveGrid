# 04 — Database ER Diagram & Schema Specification (v1.1)

**Database:** PostgreSQL 16+ (Managed via Flyway; `ddl-auto=validate`)  
**Baseline Status:** Frozen v1.1 (Pre-Migration)

---

## 1. Entity-Relationship Diagram

```mermaid
erDiagram
    USERS ||--o{ USER_DEPARTMENTS : "belongs to"
    DEPARTMENTS ||--o{ USER_DEPARTMENTS : "has staff"
    DEPARTMENTS ||--o{ GRIEVANCE_CATEGORIES : "owns default"
    USERS ||--o{ GRIEVANCE_CASES : "submits (citizen)"
    USERS ||--o{ GRIEVANCE_CASES : "assigned (officer)"
    DEPARTMENTS ||--o{ GRIEVANCE_CASES : "handles"
    GRIEVANCE_CATEGORIES ||--o{ GRIEVANCE_CASES : "classifies"

    GRIEVANCE_CASES ||--o{ CASE_ASSIGNMENTS : "tracks owners"
    GRIEVANCE_CASES ||--o{ CASE_STATUS_HISTORY : "records transitions"
    GRIEVANCE_CASES ||--o{ CASE_ACTIONS : "logs notes"
    GRIEVANCE_CASES ||--o{ SLA_TRACKING : "monitors deadlines"
    GRIEVANCE_CASES ||--o{ AUDIT_EVENTS : "audits"
    USERS ||--o{ IDEMPOTENCY_RECORDS : "scoped per user"

    USERS {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar full_name
        varchar role
        boolean is_active
        timestamptz created_at
    }

    DEPARTMENTS {
        bigint id PK
        varchar code UK
        varchar name
        boolean is_active
    }

    USER_DEPARTMENTS {
        bigint user_id PK,FK
        bigint department_id PK,FK
    }

    GRIEVANCE_CATEGORIES {
        bigint id PK
        varchar code UK
        varchar name
        bigint default_department_id FK
        int default_sla_hours
    }

    GRIEVANCE_CASES {
        bigint id PK
        varchar reference_number UK
        bigint citizen_id FK
        bigint category_id FK
        bigint department_id FK
        bigint current_assignee_id FK
        varchar title
        text description
        varchar location_text
        varchar status
        boolean is_escalated
        smallint escalation_level
        text resolution_summary
        bigint version
        timestamptz created_at
        timestamptz updated_at
    }

    CASE_ASSIGNMENTS {
        bigint id PK
        bigint case_id FK
        bigint department_id FK
        bigint officer_id FK
        bigint assigned_by FK
        boolean is_active
        timestamptz assigned_at
        timestamptz unassigned_at
        varchar unassign_reason
    }

    CASE_STATUS_HISTORY {
        bigint id PK
        bigint case_id FK
        varchar from_status
        varchar to_status
        bigint from_department_id FK
        bigint to_department_id FK
        bigint changed_by FK
        text reason
        timestamptz changed_at
    }

    CASE_ACTIONS {
        bigint id PK
        bigint case_id FK
        bigint actor_id FK
        varchar action_type
        text note
        boolean is_public
        timestamptz created_at
    }

    SLA_TRACKING {
        bigint id PK
        bigint case_id FK
        smallint escalation_level
        timestamptz deadline
        timestamptz paused_at
        varchar sla_status
        boolean is_breached
        timestamptz breached_at
        timestamptz escalated_at
        timestamptz created_at
    }

    AUDIT_EVENTS {
        bigint id PK
        bigint case_id FK
        bigint actor_id FK
        varchar actor_role
        varchar event_type
        jsonb payload
        timestamptz created_at
    }

    IDEMPOTENCY_RECORDS {
        bigint id PK
        varchar idempotency_key
        bigint user_id FK
        char request_hash
        int response_status
        jsonb response_body
        timestamptz created_at
        timestamptz expires_at
    }

    OUTBOX_EVENTS {
        bigint id PK
        varchar aggregate_type
        bigint aggregate_id
        varchar event_type
        jsonb payload
        varchar status
        timestamptz created_at
        timestamptz processed_at
    }
```

---

## 2. Sequences, Constraints & Indexes

| Object / Table | Definition | Engineering Purpose |
|---|---|---|
| `grievance_case_ref_seq` | `CREATE SEQUENCE grievance_case_ref_seq START 1` | Lock-free atomic allocation for `RG-YYYY-XXXXXX` (never `COUNT(*)`) |
| `grievance_cases` | `CHECK (status IN (...8 statuses...))` | Blocks illegal status strings at storage layer |
| `grievance_cases` | `IDX (department_id, status)`, `IDX (current_assignee_id, status)`, `IDX (citizen_id, created_at DESC)` | Serves role-scoped SQL queue queries without table scans |
| `case_assignments` | `UNIQUE INDEX uq_active_assignment_per_case ON (case_id) WHERE is_active = TRUE` | Guarantees at most **one** active officer per case at DB level |
| `sla_tracking` | `CHECK (sla_status IN ('PENDING', 'PAUSED', 'COMPLETED'))` | Decouples clock state from permanent breach flags |
| `sla_tracking` | `CHECK (escalation_level = 1)` + `UNIQUE (case_id, escalation_level)` | Enforces L1-only in v1 and prevents duplicate escalation |
| `sla_tracking` | `IDX (deadline ASC) WHERE sla_status = 'PENDING' AND is_breached = FALSE` | Partial index directly serving `FOR UPDATE SKIP LOCKED` worker |
| `idempotency_records` | `UNIQUE (idempotency_key, user_id)` + `IDX (expires_at)` | Single-transaction conflict arbitration + TTL cleanup |
| `outbox_events` | `IDX (created_at ASC) WHERE status = 'PENDING'` | Fast polling for future notification relay worker |

---

## 3. Modeling Invariants
* **`current_assignee_id` vs. `case_assignments`:** `current_assignee_id` is the current-state projection on `grievance_cases` (ensuring `@Version` increments on assignment); `case_assignments` is the historical ledger. Both are always updated in one transaction.
* **`case_actions`:** Inserting an investigation note does **not** increment `grievance_cases.version`, preventing non-stateful notes from causing false `409` conflicts.