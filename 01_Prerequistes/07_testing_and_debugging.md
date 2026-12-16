# 07. Testing & Debugging (JUnit 5, Mockito & Testcontainers)

> **ResolveGrid Context:** Your 10 engineering acceptance criteria are proven through automated tests—especially real PostgreSQL concurrency tests using Testcontainers.

---

## 1. The Testing Pyramid for ResolveGrid

| Layer | Tools | Speed | What to Test |
|---|---|---|---|
| **Unit Tests** | JUnit 5 + Mockito | Milliseconds | `WorkflowEngine` transition rules, SLA pause/resume math, `CaseAuthorizationService` logic |
| **Web / Slice Tests** | `@WebMvcTest` + `MockMvc` | Fast | DTO `@Valid` rules, RFC 9457 error formatting, HTTP status codes |
| **Integration Tests** | `@SpringBootTest` + **Testcontainers (PostgreSQL)** | Seconds | All 10 acceptance criteria: optimistic locking, idempotency races, `SKIP LOCKED`, rollback integrity |

## 2. JUnit 5 + Mockito Basics
Follow the **Arrange $\rightarrow$ Act $\rightarrow$ Assert** pattern:
```java
@ExtendWith(MockitoExtension.class)
class WorkflowEngineTest {
    @Test
    void shouldRejectTransitionFromClosedStatus() {
        // Arrange
        WorkflowEngine engine = new WorkflowEngine();

        // Act & Assert
        assertThrows(IllegalStateTransitionException.class, () ->
            engine.validateTransition(CaseStatus.CLOSED, CaseStatus.IN_PROGRESS, "reopen")
        );
    }
}
```

## 3. Why Testcontainers Instead of H2?
* H2 is an in-memory database that does **not** accurately simulate PostgreSQL's `FOR UPDATE SKIP LOCKED`, partial unique indexes (`WHERE is_active = TRUE`), `ON CONFLICT DO NOTHING`, or `JSONB`.
* **Testcontainers** spins up a real `postgres:16-alpine` Docker container during `mvn test`, runs your real Flyway migrations, and tears it down automatically.

## 4. Testing Concurrency & Race Conditions
To prove two supervisors cannot assign the same case simultaneously (or two SLA workers cannot double-escalate):
1. Use `ExecutorService` with 2 threads.
2. Use a `CountDownLatch` so both threads fire at the exact same millisecond.
3. Collect both futures and assert:
   * Exactly **1** succeeds (`200 OK`).
   * Exactly **1** fails with `409 Conflict` (`OptimisticLockingFailureException` / `StaleCaseVersionException`).
   * Database contains exactly **1** active row in `case_assignments`.

## 5. Practical Debugging Habits
* **Read the Stack Trace Bottom-Up:** Find the `Caused by:` root exception first—that is almost always the real bug.
* **Inspect Generated SQL:** Temporarily enable `spring.jpa.show-sql=true` (or `logging.level.org.hibernate.SQL=DEBUG`) during local development to catch N+1 queries and verify Hibernate's `WHERE id = ? AND version = ?`.
* **Use IDE Breakpoints:** Step into `@PreAuthorize` or `@Transactional` methods in IntelliJ/VS Code instead of littering code with `System.out.println`.

## 6. Quick Self-Check Before Coding
- [ ] Why is Testcontainers with PostgreSQL required instead of H2 for ResolveGrid?
- [ ] How do `ExecutorService` and `CountDownLatch` simulate a real race condition in a JUnit test?
- [ ] Where do you look first in a long Java stack trace?