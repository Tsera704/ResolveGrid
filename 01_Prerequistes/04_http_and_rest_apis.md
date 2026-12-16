# 04. HTTP & REST API Design

> **ResolveGrid Context:** ResolveGrid exposes a clean, contract-first REST API with strict HTTP semantics, idempotency headers, and RFC 9457 error responses.

---

## 1. HTTP Methods & Semantics
| Method | Purpose | Safe? | Idempotent? | ResolveGrid Example |
|---|---|---|---|---|
| `GET` | Retrieve resource(s) | Yes | Yes | `GET /api/v1/cases/{id}` |
| `POST` | Create resource or execute command | No | No (unless keyed) | `POST /api/v1/grievances`, `POST /api/v1/cases/{id}/assign` |
| `PUT` | Full replacement | No | Yes | *(Not needed in MVP)* |
| `PATCH` | Partial update | No | No | *(Replaced by explicit commands like `/transition`)* |
| `DELETE` | Remove resource | No | Yes | *(Avoided—cases are never deleted, only `CLOSED`/`REJECTED`)* |

## 2. Status Codes You Must Use Accurately
* **`200 OK`:** Successful read or state-transition command.
* **`201 Created`:** New resource created (`POST /grievances`, `POST /actions`).
* **`400 Bad Request`:** Validation failure (blank title, missing mandatory `reason` on transfer).
* **`401 Unauthorized`:** Missing, expired, or invalid JWT token.
* **`403 Forbidden`:** Authenticated staff user lacks permission for this department/case/action.
* **`404 Not Found`:** Case does not exist—OR a `CITIZEN` attempted to access another citizen's case (prevents enumeration).
* **`409 Conflict`:** `expectedVersion` mismatch or concurrent optimistic-locking failure.
* **`422 Unprocessable Entity`:** Syntactically valid JSON, but violates a domain rule (e.g., illegal state transition `REGISTERED -> RESOLVED`, or idempotency key reused with a different payload).

## 3. Headers & Authentication
* **`Authorization: Bearer <jwt>`:** Carries the signed JWT identifying the user (`sub = userId`).
* **`Content-Type: application/json`:** Request/response payload format.
* **`Idempotency-Key: <uuid>`:** Client-generated UUID on `POST /api/v1/grievances` so network retries do not create duplicate cases.

## 4. Standardized Error Format (RFC 9457 Problem Details)
Every error response returns `Content-Type: application/problem+json`:
```json
{
  "type": "https://resolvegrid.dev/errors/stale-case-version",
  "title": "Stale Case Version",
  "status": 409,
  "detail": "Case 101 is at version 3, but expectedVersion was 2.",
  "instance": "/api/v1/cases/101/assign",
  "errorCode": "STALE_CASE_VERSION",
  "timestamp": "2026-12-16T07:15:00Z"
}
```

## 5. Pagination, Filtering & Sorting
* Never return unbounded lists from `GET /api/v1/cases`.
* Standard query parameters:
  `GET /api/v1/cases?status=IN_PROGRESS&escalated=true&page=0&size=20&sort=createdAt,desc`
* Always enforce a maximum `size` (e.g., `100`) to protect the database.

## 6. Quick Self-Check Before Coding
- [ ] When should ResolveGrid return `403` vs `404` vs `401`?
- [ ] When should ResolveGrid return `400` vs `409` vs `422`?
- [ ] Why do we use explicit command endpoints (`/assign`, `/transfer`, `/transition`) instead of a generic `PATCH /cases/{id}`?