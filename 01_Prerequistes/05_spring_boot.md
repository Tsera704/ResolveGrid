# 05. Spring Boot 3 Essentials

> **ResolveGrid Context:** Spring Boot 3 wires together your modular monolith—handling dependency injection, HTTP routing, JPA persistence, transaction boundaries, security, and scheduled workers.

---

## 1. IoC Container & Dependency Injection (DI)
* Spring manages objects called **Beans** (`@RestController`, `@Service`, `@Repository`, `@Component`).
* **Always use Constructor Injection** (never `@Autowired` on fields):
  ```java
  @Service
  public class CaseWorkflowOrchestrator {
      private final CaseRepository caseRepository;
      private final AuditEventWriter auditWriter;

      public CaseWorkflowOrchestrator(CaseRepository caseRepository, AuditEventWriter auditWriter) {
          this.caseRepository = caseRepository;
          this.auditWriter = auditWriter;
      }
  }
  ```
  *Why?* Dependencies are `final`, required at compile time, and trivial to mock in unit tests.

## 2. Layered Request Flow
1. **Controller (`@RestController`):** Parses HTTP, runs `@Valid` on DTOs, delegates to orchestrator/service, returns `ResponseEntity`. Zero business logic here.
2. **Application Orchestrator / Service (`@Service`):** Owns `@Transactional`, enforces business rules, coordinates modules.
3. **Repository (`JpaRepository`):** Talks to PostgreSQL via Spring Data JPA or native SQL.

## 3. Spring Data JPA & Hibernate Gotchas
* **`@Entity` & `@Version`:** Put `@Version private Long version;` on `GrievanceCase`. Hibernate automatically adds `AND version = ?` to `UPDATE` statements.
* **Avoid `spring.jpa.hibernate.ddl-auto=update`:** Always set `ddl-auto=validate` and let **Flyway** (`db/migration/V1__init_schema.sql`) own schema changes.
* **N+1 Query Problem:** Default `@ManyToOne` is `EAGER`. Always set `fetch = FetchType.LAZY` on relationships and use `JOIN FETCH` or DTO projections when loading lists.
* **Open-in-View Warning:** Set `spring.jpa.open-in-view=false` so Hibernate never runs sneaky SQL queries while serializing JSON in the controller.

## 4. `@Transactional` Mastery
* Place `@Transactional` on the **application orchestrator method** so case update, assignment history, SLA update, audit event, and outbox row commit or roll back atomically.
* Use `@Transactional(readOnly = true)` on read-only query methods for better performance.
* **Self-Invocation Trap:** Calling a `@Transactional` method from another method inside the *same* class bypasses the Spring proxy and ignores `@Transactional`. Always call across beans.

## 5. Spring Security 6 & Method Security
* Stateless JWT filter (`OncePerRequestFilter`) extracts `userId` and sets `SecurityContextHolder`.
* Enable `@EnableMethodSecurity` and annotate service methods:
  ```java
  @PreAuthorize("@caseAuth.canAssign(#caseId, authentication)")
  public CaseDetailResponse assignCase(Long caseId, AssignCaseRequest request) { ... }
  ```
* `GlobalExceptionHandler` (`@RestControllerAdvice`) translates domain exceptions into RFC 9457 `ProblemDetail`.

## 6. Configuration & Profiles
* `application.yml` — shared defaults.
* `application-local.yml` — local Docker PostgreSQL credentials.
* `application-test.yml` — Testcontainers configuration.
* Never hardcode JWT secrets or DB passwords in Git; use environment variables (`${JWT_SECRET}`).

## 7. Quick Self-Check Before Coding
- [ ] Why should `spring.jpa.open-in-view` be `false` and `ddl-auto` be `validate`?
- [ ] What happens if a `@Transactional` method throws an unchecked `RuntimeException`?
- [ ] Why is constructor injection preferred over field `@Autowired`?