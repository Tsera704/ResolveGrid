# 06 — API Contract (v1.1)

**Base Path:** `/api/v1`  
**Error Standard:** RFC 9457 Problem Details (`application/problem+json`)  
**Baseline Status:** Frozen v1.1 (Pre-Migration)

---

## 1. Global Conventions
* **Authentication:** `Authorization: Bearer <jwt>` on all endpoints except `/auth/**`.
* **Timestamps:** ISO-8601 UTC (`2026-12-16T07:15:00Z`).
* **Pagination:** `page` (0-indexed), `size` (default `20`, max `100`), `sort` (e.g., `createdAt,desc`).
* **HTTP Auth Error Policy:**
  * `401 Unauthorized` — Missing, expired, or invalid JWT.
  * `404 Not Found` — Case does not exist **or** `CITIZEN` attempted to access another citizen's case.
  * `403 Forbidden` — Authenticated staff (`OFFICER`, `SUPERVISOR`, `PLATFORM_ADMIN`) attempting an out-of-scope or disallowed operation.

---

## 2. Endpoint Matrix

| Method | Endpoint | Auth Policy | Key Headers / Params | Success |
|---|---|---|---|---|
| `POST` | `/auth/register` | Public | — | `201 Created` |
| `POST` | `/auth/login` | Public | — | `200 OK` |
| `POST` | `/grievances` | `CITIZEN` | `Idempotency-Key` (required) | `201 Created` (or replay) |
| `GET` | `/cases` | Authenticated (SQL-scoped) | `status`, `departmentId`, `escalated`, `assigneeId`, `page`, `size` | `200 OK` |
| `GET` | `/cases/{id}` | `@caseAuth.canView` | — | `200 OK` |
| `POST` | `/cases/{id}/assign` | `@caseAuth.canAssign` | Body: `expectedVersion` | `200 OK` |
| `POST` | `/cases/{id}/transfer` | `@caseAuth.canTransfer` | Body: `expectedVersion`, `reason` | `200 OK` |
| `POST` | `/cases/{id}/transition` | `@caseAuth.canTransition` | Body: `expectedVersion`, `targetStatus`, `reason` | `200 OK` |
| `POST` | `/cases/{id}/actions` | `@caseAuth.canAddAction` | Body: `note`, `isPublic` | `201 Created` |
| `GET` | `/cases/{id}/history` | `@caseAuth.canView` | — | `200 OK` |

---

## 3. Core DTOs (Java 21 Records + Jakarta Validation)

```java
// POST /api/v1/grievances (Header: Idempotency-Key)
public record CreateGrievanceRequest(
    @NotBlank @Size(max = 50) String categoryCode,
    @NotBlank @Size(min = 5, max = 200) String title,
    @NotBlank @Size(min = 10, max = 4000) String description,
    @NotBlank @Size(max = 255) String locationText
) {}

// POST /api/v1/cases/{id}/assign
public record AssignCaseRequest(
    @NotNull Long officerId,
    @Size(max = 500) String reason,
    @NotNull Long expectedVersion
) {}

// POST /api/v1/cases/{id}/transfer
public record TransferCaseRequest(
    @NotNull Long targetDepartmentId,
    @NotBlank @Size(min = 10, max = 1000) String reason,
    @NotNull Long expectedVersion
) {}

// POST /api/v1/cases/{id}/transition
public record TransitionCaseRequest(
    @NotNull CaseStatus targetStatus,
    @Size(max = 2000) String reason,
    @NotNull Long expectedVersion
) {}

// POST /api/v1/cases/{id}/actions
public record AddCaseActionRequest(
    @NotBlank @Size(min = 5, max = 2000) String note,
    boolean isPublic
) {}

// Case Detail Response
public record CaseDetailResponse(
    Long id,
    String referenceNumber,
    String title,
    String description,
    String locationText,
    CaseStatus status,
    String categoryCode,
    Long departmentId,
    String departmentCode,
    Long currentAssigneeId,
    boolean isEscalated,
    short escalationLevel,
    Instant slaDeadline,
    String slaStatus,
    boolean isSlaBreached,
    String resolutionSummary,
    Long version,
    Instant createdAt,
    Instant updatedAt
) {}
```

---

## 4. RFC 9457 Error Format & Error Codes

```json
{
  "type": "https://resolvegrid.dev/errors/stale-case-version",
  "title": "Stale Case Version",
  "status": 409,
  "detail": "Case 101 is at version 3, but expectedVersion was 2.",
  "instance": "/api/v1/cases/101/assign",
  "errorCode": "STALE_CASE_VERSION",
  "timestamp": "2026-12-16T07:15:00Z",
  "fieldErrors": []
}
```

| HTTP Status | `errorCode` | Trigger |
|---|---|---|
| `400` | `VALIDATION_FAILED` / `REASON_REQUIRED` | Bean validation failure or missing mandatory reason |
| `401` | `AUTHENTICATION_REQUIRED` | Missing/invalid/expired JWT |
| `403` | `ACCESS_DENIED` | Out-of-scope staff member or disallowed role action |
| `404` | `CASE_NOT_FOUND` | Unknown case ID or cross-citizen access |
| `409` | `STALE_CASE_VERSION` | `expectedVersion` mismatch or Hibernate optimistic lock failure |
| `422` | `ILLEGAL_STATE_TRANSITION` | Disallowed workflow transition or terminal state mutation |
| `422` | `OFFICER_DEPARTMENT_MISMATCH` | Assigning officer outside the case's department |
| `422` | `INVALID_TRANSFER_TARGET` | Transferring case to its own current department |
| `422` | `IDEMPOTENCY_PAYLOAD_MISMATCH` | Same `Idempotency-Key` reused with a different request hash |