# 01. Java Fundamentals (Java 21 Edition)

> **ResolveGrid Context:** ResolveGrid uses **Java 21 (LTS)**. Focus on modern Java features that keep backend code clean, immutable, and safe under concurrency.

---

## 1. JVM, JRE, and JDK
* **JDK (Java Development Kit):** Tools to compile (`javac`), debug, and run Java apps. You install JDK 21 on your machine.
* **JRE (Java Runtime Environment):** Libraries + JVM needed to run compiled `.class` bytecode.
* **JVM (Java Virtual Machine):** Executes bytecode, manages memory (Heap for objects, Stack for method frames/local primitives), and runs Garbage Collection (G1GC by default).

## 2. Primitives vs. Wrapper Types
* **Primitives:** `int`, `long`, `boolean`, `double` — stored directly, cannot be `null`.
* **Wrappers:** `Integer`, `Long`, `Boolean`, `Double` — objects on the Heap, can be `null`.
* **ResolveGrid Rule:**
  * Use `Long` (wrapper) for Entity IDs and `expectedVersion` in DTOs so you can detect missing (`null`) values during validation.
  * Always compare wrapper objects with `.equals()`, **never** `==` (Java caches `Long` values only between `-128` and `127`; `Long.valueOf(200) == Long.valueOf(200)` is `false`!).

## 3. Strings & Immutability
* `String` is immutable and stored in the String Pool.
* Never concatenate strings inside loops with `+`; use `StringBuilder`.
* Use Java **Text Blocks** (`""" ... """`) for multi-line native SQL queries (like your `FOR UPDATE SKIP LOCKED` query).

## 4. Modern Java 21 Features You Will Use Daily

### Records (DTOs & Value Objects)
Immutable data carriers with auto-generated constructor, getters, `equals()`, `hashCode()`, and `toString()`.
```java
public record AssignCaseRequest(
    Long officerId,
    String reason,
    Long expectedVersion
) {}
```

### Enums with Behavior (State Machines)
Use `enum` for `CaseStatus`, `Role`, and `SlaStatus` instead of raw strings.
```java
public enum CaseStatus {
    REGISTERED, UNDER_REVIEW, IN_PROGRESS, NEEDS_INFO,
    RESOLUTION_PROPOSED, RESOLVED, CLOSED, REJECTED;

    public boolean isTerminal() {
        return this == CLOSED || this == REJECTED;
    }
}
```

### `Optional<T>` (Null Safety)
* Return `Optional<GrievanceCase>` from repository lookups (`findById`).
* **Do:** `caseRepo.findById(id).orElseThrow(() -> new CaseNotFoundException(id));`
* **Don't:** Never use `Optional` as a field in a JPA `@Entity` or as a method parameter.

### `java.time` API (Time & SLA Math)
* **Never** use legacy `java.util.Date` or `Calendar`.
* Use `Instant` for all database timestamps (`TIMESTAMPTZ` in PostgreSQL) and UTC math.
* Use `Duration` for SLA pause/resume calculations:
  ```java
  Duration pausedDuration = Duration.between(sla.getPausedAt(), Instant.now());
  Instant newDeadline = sla.getDeadline().plus(pausedDuration);
  ```

## 5. Exception Handling
* **Checked Exceptions** (`IOException`, `SQLException`): Compiler forces you to catch or declare `throws`.
* **Unchecked Exceptions** (`RuntimeException` subclasses): Used for domain and application errors in Spring Boot.
* **ResolveGrid Rule:** Create custom `RuntimeException` subclasses (`StaleCaseVersionException`, `IllegalStateTransitionException`, `CaseNotFoundException`) so Spring `@Transactional` rolls back automatically on failure and `GlobalExceptionHandler` maps them to RFC 9457 `ProblemDetail`.

## 6. Quick Self-Check Before Coding
- [ ] Can you explain why `Long` comparison must use `.equals()`?
- [ ] Can you write a Java `record` and an `enum` with a helper method?
- [ ] Do you know why `Instant` + `Duration` is used instead of `LocalDateTime` for SLAs?