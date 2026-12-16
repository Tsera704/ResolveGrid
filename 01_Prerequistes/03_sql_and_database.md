# 03. SQL & PostgreSQL Essentials

> **ResolveGrid Context:** PostgreSQL is not just passive storage—it enforces ResolveGrid's hardest invariants (single active assignment, idempotency arbitration, and multi-instance SLA locking).

---

## 1. Relational Fundamentals
* **Primary Key (`BIGSERIAL` / `IDENTITY`):** Uniquely identifies each row.
* **Foreign Key (`REFERENCES`):** Guarantees referential integrity (e.g., a case cannot point to a non-existent department).
* **Constraints:**
  * `NOT NULL` — prevents missing required fields.
  * `UNIQUE` — enforces uniqueness across one or more columns, e.g., `UNIQUE (idempotency_key, user_id)`.
  * `CHECK` — enforces domain rules at DB level, e.g., `CHECK (escalation_level = 1)`.

## 2. Indexes & Query Performance
* **B-Tree Index (Default):** Speeds up `WHERE`, `JOIN`, and `ORDER BY` clauses.
* **Composite Index Order Matters:** An index on `(department_id, status)` serves queries filtering by `department_id` alone OR `(department_id AND status)`, but **not** `status` alone.
* **Partial Index (PostgreSQL Superpower):** Indexes only rows matching a condition.
  * Single active assignment invariant:
    ```sql
    CREATE UNIQUE INDEX uq_active_assignment_per_case
        ON case_assignments (case_id)
        WHERE is_active = TRUE;
    ```
  * Fast SLA worker queue:
    ```sql
    CREATE INDEX idx_sla_overdue_claim
        ON sla_tracking (deadline ASC)
        WHERE sla_status = 'PENDING' AND is_breached = FALSE;
    ```

## 3. ACID Transactions & Isolation Levels
* **Atomicity:** All statements in a transaction succeed together or roll back together.
* **Consistency:** All constraints (`FK`, `UNIQUE`, `CHECK`) hold before and after commit.
* **Isolation:** PostgreSQL's default is **`READ COMMITTED`**—a transaction only sees data committed before each statement begins.
* **Durability:** Committed data survives crashes (Write-Ahead Log / WAL).

## 4. Concurrency Control in PostgreSQL

### Optimistic Locking (Application + DB)
* Used for `grievance_cases` updates.
* Hibernate executes:
  ```sql
  UPDATE grievance_cases
  SET current_assignee_id = ?, version = version + 1
  WHERE id = ? AND version = ?;
  ```
* If `0` rows are updated, another transaction already committed a newer version $\rightarrow$ throw `409 Conflict`.

### Pessimistic Row Claiming (`FOR UPDATE SKIP LOCKED`)
* Used by the SLA escalation worker across multiple instances:
  ```sql
  SELECT * FROM sla_tracking
  WHERE sla_status = 'PENDING'
    AND is_breached = FALSE
    AND deadline < NOW()
  ORDER BY deadline ASC
  FOR UPDATE SKIP LOCKED
  LIMIT 50;
  ```
* Locks the selected rows for the current transaction and instructs competing workers to skip locked rows instead of waiting or double-processing.

### Atomic Conflict Arbitration (`INSERT ... ON CONFLICT`)
* Used for single-transaction idempotency:
  ```sql
  INSERT INTO idempotency_records (idempotency_key, user_id, request_hash, expires_at)
  VALUES (:key, :userId, :hash, NOW() + INTERVAL '24 hours')
  ON CONFLICT (idempotency_key, user_id) DO NOTHING
  RETURNING id;
  ```

## 5. Sequences & JSONB
* **Sequences (`CREATE SEQUENCE`):** Thread-safe, lock-free atomic number generation (`nextval('grievance_case_ref_seq')`) for `RG-2026-000101`. Never use `SELECT COUNT(*) + 1`.
* **JSONB:** Binary JSON column type used in `audit_events.payload` and `idempotency_records.response_body` for structured, queryable metadata.

## 6. Quick Self-Check Before Coding
- [ ] Why does a partial unique index guarantee at most one active officer per case?
- [ ] What is the difference between `FOR UPDATE` and `FOR UPDATE SKIP LOCKED`?
- [ ] Why is `COUNT(*) + 1` broken for generating case reference numbers under concurrency?