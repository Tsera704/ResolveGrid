# 05 — Workflow State Machine & Transaction Boundaries (v1.1)

**Baseline Status:** Frozen v1.1 (Pre-Migration)

---

## 1. Case Lifecycle State Diagram

Escalation (`is_escalated`, `escalation_level`) is orthogonal and never replaces `status`. `CLOSED` and `REJECTED` are strictly terminal in v1.

```mermaid
stateDiagram-v2
    [*] --> REGISTERED : Citizen submits (valid + routed)
    REGISTERED --> UNDER_REVIEW : Supervisor assigns officer
    REGISTERED --> REJECTED : Supervisor rejects (reason req)
    UNDER_REVIEW --> IN_PROGRESS : Assigned Officer starts work
    UNDER_REVIEW --> REGISTERED : Supervisor transfers dept (reason req)
    UNDER_REVIEW --> REJECTED : Supervisor rejects (reason req)
    IN_PROGRESS --> NEEDS_INFO : Assigned Officer requests info (reason req)
    NEEDS_INFO --> IN_PROGRESS : Citizen supplies info (note req)
    IN_PROGRESS --> REGISTERED : Supervisor transfers dept (reason req)
    IN_PROGRESS --> RESOLUTION_PROPOSED : Assigned Officer proposes (summary req)
    RESOLUTION_PROPOSED --> RESOLVED : Supervisor approves
    RESOLUTION_PROPOSED --> IN_PROGRESS : Supervisor rejects proposal (reason req)
    RESOLVED --> CLOSED : Supervisor closes
    CLOSED --> [*]
    REJECTED --> [*]
```

---

## 2. Explicit SLA Clock Mapping

| Case Workflow Status | `sla_status` | Clock Behavior |
|---|---|---|
| `REGISTERED`, `UNDER_REVIEW`, `IN_PROGRESS` | `PENDING` | Running |
| `NEEDS_INFO`, `RESOLUTION_PROPOSED` | `PAUSED` | Clock paused (`paused_at = NOW()`) |
| `RESOLVED`, `CLOSED`, `REJECTED` | `COMPLETED` | Permanently stopped |

* **Pause/Resume Rule:** On resume to `PENDING`, `deadline = deadline + (NOW() - paused_at)` and `paused_at = NULL`.
* **Breach Preservation Rule:** If an already-overdue case (`is_breached = TRUE`) enters `PAUSED`, `is_breached`, `breached_at`, and `escalated_at` are **never** cleared.

---

## 3. Allowed Transitions Matrix

| From | To | Endpoint | Authorized Actor | Mandatory Input | Audit Event |
|---|---|---|---|---|---|
| *(New)* | `REGISTERED` | `POST /grievances` | `CITIZEN` | `categoryCode`, `title`, `description`, `locationText` | `CASE_REGISTERED` |
| `REGISTERED` | `UNDER_REVIEW` | `POST /cases/{id}/assign` | `SUPERVISOR` (`case.dept`) | `officerId` (in `case.dept`), `expectedVersion` | `CASE_ASSIGNED` |
| `UNDER_REVIEW` / `IN_PROGRESS` | *(Same)* | `POST /cases/{id}/assign` | `SUPERVISOR` (`case.dept`) | `officerId`, `reason`, `expectedVersion` | `CASE_REASSIGNED` |
| `UNDER_REVIEW` | `IN_PROGRESS` | `POST /cases/{id}/transition` | `OFFICER` (`currentAssigneeId`) | `expectedVersion` | `WORK_STARTED` |
| `IN_PROGRESS` | `NEEDS_INFO` | `POST /cases/{id}/transition` | `OFFICER` (`currentAssigneeId`) | `reason`, `expectedVersion` | `INFO_REQUESTED` |
| `NEEDS_INFO` | `IN_PROGRESS` | `POST /cases/{id}/transition` | `CITIZEN` (`case.citizenId`) | `reason`, `expectedVersion` | `INFO_PROVIDED` |
| `UNDER_REVIEW` / `IN_PROGRESS` | `REGISTERED` | `POST /cases/{id}/transfer` | `SUPERVISOR` (`case.dept`) | `targetDepartmentId != case.dept`, `reason`, `expectedVersion` | `CASE_TRANSFERRED` |
| `IN_PROGRESS` | `RESOLUTION_PROPOSED` | `POST /cases/{id}/transition` | `OFFICER` (`currentAssigneeId`) | `reason` (`resolution_summary`), `expectedVersion` | `RESOLUTION_PROPOSED` |
| `RESOLUTION_PROPOSED` | `RESOLVED` | `POST /cases/{id}/transition` | `SUPERVISOR` (`case.dept`) | `expectedVersion` | `CASE_RESOLVED` |
| `RESOLUTION_PROPOSED` | `IN_PROGRESS` | `POST /cases/{id}/transition` | `SUPERVISOR` (`case.dept`) | `reason`, `expectedVersion` | `RESOLUTION_REJECTED` |
| `RESOLVED` | `CLOSED` | `POST /cases/{id}/transition` | `SUPERVISOR` (`case.dept`) | `expectedVersion` | `CASE_CLOSED` |
| `REGISTERED` / `UNDER_REVIEW` | `REJECTED` | `POST /cases/{id}/transition` | `SUPERVISOR` (`case.dept`) | `reason`, `expectedVersion` | `CASE_REJECTED` |

---

## 4. Explicit Atomic Transaction Boundaries

### A. Department Transfer (`POST /cases/{id}/transfer`)
```text
BEGIN TRANSACTION
 1. Load case; verify live supervisor membership in case.department_id (else 403).
 2. Verify case.version == request.expectedVersion (else 409).
 3. Verify case.status IN (UNDER_REVIEW, IN_PROGRESS) (else 422).
 4. Verify targetDepartmentId exists, is active, != case.department_id (else 422); non-blank reason (else 400).
 5. Deactivate active case_assignments row (is_active = FALSE, unassigned_at = NOW(), unassign_reason = reason).
 6. Update grievance_cases: current_assignee_id = NULL, department_id = targetDepartmentId, status = REGISTERED.
 7. Append case_status_history (from_status -> REGISTERED, from_dept -> to_dept, reason).
 8. Retain SLA row in PENDING (original deadline preserved in v1).
 9. Append audit_events (CASE_TRANSFERRED) and outbox_events.
10. Flush JPA -> Hibernate enforces WHERE id = ? AND version = ? and increments version.
COMMIT
```

### B. Assignment / Reassignment (`POST /cases/{id}/assign`)
```text
BEGIN TRANSACTION
 1. Load case; verify live supervisor membership in case.department_id (else 403).
 2. Verify case.version == request.expectedVersion (else 409).
 3. Verify case.status IN (REGISTERED, UNDER_REVIEW, IN_PROGRESS) (else 422).
 4. Verify officerId is active, role = OFFICER, and belongs to case.department_id (else 422).
 5. If reassigning, verify non-blank reason (else 400) and deactivate prior active case_assignments row.
 6. Insert new active case_assignments row (is_active = TRUE).
 7. Update grievance_cases: current_assignee_id = officerId; if REGISTERED -> UNDER_REVIEW + case_status_history.
 8. Append audit_events (CASE_ASSIGNED / CASE_REASSIGNED) and outbox_events.
 9. Flush JPA -> version incremented atomically.
COMMIT
```

### C. Resolution Approval & Terminal Rejection
* **Approval (`RESOLUTION_PROPOSED -> RESOLVED`):** Verify supervisor + `expectedVersion` $\rightarrow$ set `status = RESOLVED` $\rightarrow$ append `case_status_history` $\rightarrow$ set `sla_status = COMPLETED`, `paused_at = NULL` (preserving breach flags) $\rightarrow$ append `audit_events` + `outbox_events` $\rightarrow$ increment version.
* **Rejection (`REGISTERED/UNDER_REVIEW -> REJECTED`):** Verify supervisor + `expectedVersion` + mandatory `reason` $\rightarrow$ deactivate active assignment (if any) $\rightarrow$ clear `current_assignee_id`, set `status = REJECTED` $\rightarrow$ append `case_status_history` $\rightarrow$ set `sla_status = COMPLETED` $\rightarrow$ append `audit_events` + `outbox_events` $\rightarrow$ increment version.

### D. Overdue SLA Escalation (`SlaEscalationOrchestrator`)
```text
BEGIN TRANSACTION
 1. Claim up to 50 rows via sla module:
    SELECT * FROM sla_tracking
    WHERE sla_status = 'PENDING' AND is_breached = FALSE AND deadline < NOW()
    ORDER BY deadline ASC FOR UPDATE SKIP LOCKED LIMIT 50;
 2. For each claimed row:
    a. Update grievance_cases via caseops: is_escalated = TRUE, escalation_level = 1 (status unchanged).
    b. Update sla_tracking via sla: is_breached = TRUE, breached_at = deadline, escalated_at = NOW().
    c. Append audit_events (actor_id = NULL, actor_role = 'SYSTEM', event_type = 'SLA_ESCALATED') & outbox_events.
 3. Commit batch and release row locks (zero external network calls inside transaction).
COMMIT
```