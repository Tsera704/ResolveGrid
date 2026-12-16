# 02. OOP, Collections, and Streams

> **ResolveGrid Context:** Clean OOP keeps your modular monolith boundaries intact; Collections and Streams power your state-transition rules, DTO mapping, and authorization checks.

---

## 1. Core OOP Principles in Backend Design
* **Encapsulation:** Keep `GrievanceCase` fields `private`. Do not expose raw `setStatus()` or `setDepartmentId()` everywhere—expose meaningful domain methods like `grievanceCase.assignTo(officerId)` or `grievanceCase.transferTo(newDeptId)` that enforce invariants.
* **Abstraction (Interfaces):** Depend on interfaces (`CaseRepository`, `AuditEventWriter`) rather than concrete implementations. This enables Spring Dependency Injection and Mockito unit testing.
* **Composition over Inheritance:** Prefer injecting helper components (`WorkflowEngine`, `SlaService`) into orchestrators rather than building deep class hierarchies.
* **SOLID in Practice:**
  * **S (Single Responsibility):** `CaseAuthorizationService` only checks permissions; `WorkflowEngine` only validates transitions.
  * **D (Dependency Inversion):** High-level application orchestrators depend on module service interfaces.

## 2. Essential Collections Framework

| Interface | Common Implementation | When to Use in ResolveGrid |
|---|---|---|
| `List<T>` | `ArrayList` | Ordered results: case history, paginated queues, batch of 50 overdue SLAs |
| `Set<T>` | `HashSet`, `EnumSet` | Unique items: user's department IDs, allowed target statuses (`EnumSet.of(...)`) |
| `Map<K, V>` | `HashMap`, `EnumMap` | Fast $O(1)$ lookups: State-Transition Matrix (`Map<CaseStatus, Set<CaseStatus>>`) |

### `equals()` and `hashCode()` Contract
* If `a.equals(b)` is `true`, `a.hashCode()` **must** equal `b.hashCode()`.
* Critical when putting objects into a `HashSet` or using them as `HashMap` keys.
* **JPA Caution:** Never use auto-generated `@Id` alone in `equals()`/`hashCode()` for unsaved entities if they are stored in a `Set` before persisting.

## 3. Immutability & Unmodifiable Collections
* Use `List.of(...)`, `Set.of(...)`, and `Map.of(...)` for static configuration like transition rules.
* Example State-Transition Matrix:
  ```java
  private static final Map<CaseStatus, Set<CaseStatus>> ALLOWED_TRANSITIONS = Map.of(
      CaseStatus.REGISTERED, EnumSet.of(CaseStatus.UNDER_REVIEW, CaseStatus.REJECTED),
      CaseStatus.UNDER_REVIEW, EnumSet.of(CaseStatus.IN_PROGRESS, CaseStatus.REGISTERED, CaseStatus.REJECTED),
      CaseStatus.IN_PROGRESS, EnumSet.of(CaseStatus.NEEDS_INFO, CaseStatus.RESOLUTION_PROPOSED, CaseStatus.REGISTERED)
  );
  ```

## 4. Lambdas & Stream API
Used for clean, declarative transformations (especially Entity $\rightarrow$ DTO mapping and filtering):
```java
List<CaseSummaryResponse> summaries = cases.stream()
    .map(caseMapper::toSummary)
    .toList(); // Java 16+ unmodifiable list
```
* **Key Operations:** `map`, `filter`, `flatMap`, `anyMatch`, `noneMatch`, `collect(Collectors.groupingBy(...))`, `toList()`.
* **Performance Rule:** Never load 100,000 rows from PostgreSQL and `.stream().filter(...)` in Java memory. Always filter and paginate in SQL (`WHERE`, `LIMIT`, `OFFSET`).

## 5. Quick Self-Check Before Coding
- [ ] Can you model a state-transition matrix using `Map<CaseStatus, Set<CaseStatus>>`?
- [ ] Do you know when to use `Set` vs `List`?
- [ ] Why should domain entities expose `assignTo()` instead of public setters on every field?