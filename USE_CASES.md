# Use Cases Specification: `awgment-commons` (`v2.0` — Java 21 / Spring Boot 3.3 SDK Implementation Contract)

**Library:** `awgment-commons` (`com.techsophy:awgment-commons`)  
**Target Stack:** Java 21 LTS · Spring Boot 3.3.5 BOM (`java-library`) · Spring 6 `RestClient` · Spring Security 6 / Jakarta Servlet · Gradle 8.10.2 · JUnit 5 · WireMock · JaCoCo · Maven Central Portal  
**Baseline Tag:** `legacy-v1-baseline` (`896c0d4`, Java 11 / Spring Boot 2.6.7 / Gradle 7.2 / artifact `0.1.6` — archived prior to modernization)  
**Modernization Branch:** `modernize/v2-java21-sdk`  
**Related Specifications:**
* [GEMINI.md](../GEMINI.md) — Mandatory TDD, complexity, security, and migration rules
* [MIGRATION_GUIDE.md](../MIGRATION_GUIDE.md) — §3.2 Dual-Track `awgment-commons` Upgrade Path
* [USE_CASES.md](../awgment-app-account/USE_CASES.md) (`v2.3` — `awgment-app-account` Implementation Contract)

---

## 1. Explicit Engineering Guarantees, Trust Boundaries & Failure Assumptions

| # | Control Area | Defined Guarantee & Mechanism | Explicit Failure Assumption / Boundary |
| :--- | :--- | :--- | :--- |
| **1** | **Zero Cross-Request / Cross-Tenant Identity Leakage** | Eliminates the legacy `static ThreadLocal<String> USER_ID` cache in `UserDetails`. All principal, issuer, subject, `userId`, and token extractions (`AwgmentTokenContext` and modernized `UserDetails`) read statelessly from the current request's `SecurityContextHolder` `Jwt` authentication, returning `Optional.empty()` on missing/null claims (never `String.valueOf(null)` -> `"null"`). | Assumes callers execute inside an authenticated Spring Security context (or pass an explicit `Jwt` / bearer token); no thread-bound mutable identity state survives across pooled servlet or virtual threads. |
| **2** | **Fail-Closed Sibling Admission & Unforgeable Service Accounts** | `ServiceAccountPrincipalDetector` authenticates service accounts strictly when both `client_id` and `azp` claims are non-blank, equal (`client_id.equals(azp)`), and `azp` is in the configured allowlist (never trusting `preferred_username` prefixes). `AwgmentActiveUserFilter` (`OncePerRequestFilter`) rejects any non-service-account human `JwtAuthenticationToken` where `awgment_status` is absent, blank, or `!= "ACTIVE"` with HTTP `403` RFC 7807 `ProblemDetail` and OWASP security headers. | Assumes upstream OIDC JWT signature, `exp`, `iss`, and `aud` validation has already run via Spring Security's `ResourceServer` filter chain before `AwgmentActiveUserFilter` executes. |
| **3** | **Account v2 & ACL v2 Wire-Contract Integrity** | `AccountProfileClient` and `AclEvaluator` target `/accounts/v2/users/me`, `/accounts/v2/acl/{id}/evaluate`, and `/accounts/v2/acl/{id}/evaluate-for-subject` using Spring 6 `RestClient` with explicit connect/read timeouts, URI-template path-variable binding + `aclId` format validation (preventing path traversal/SSRF), proper `context` forwarding (fixing the legacy `new HashMap<>()` drop bug), and fail-closed `AclDecision.effectiveAllowed()` (`"allow"` only; `"deny"` or `"undefined"` evaluates to `false`). | Assumes `awgment.commons.gateway-url` uses an explicit `http://` or `https://` base URI configured by deployment ops; untrusted `aclId` inputs failing validation are rejected client-side before issuing any HTTP call. |
| **4** | **Safe Query Filter AST & Injection Resistance** | `Filters` is null-safe across empty/null operation maps and null operation entries, supports `buildAndQuery`, `buildOrQuery`, and nested composite `AND`/`OR` groupings, uses strict Jackson polymorphic deserialization (rejecting empty `{}` or ambiguous payloads), validates field names against an optional caller-supplied allowlist, and provides SQL/regex wildcard-escaping utilities for `LikeOperation`. | Assumes downstream persistence adapters implement `QueryBuilder<T>` using parameterized queries (JPA Criteria / JPQL / prepared SQL); `awgment-commons` escapes wildcard metacharacters and validates field names, while the repository layer binds parameter values safely. |
| **5** | **Clean Library Packaging & Supply-Chain Security** | Migrates `build.gradle` from the Spring Boot application plugin to `java-library` + Spring Boot `3.3.5` BOM (`io.spring.dependency-management`), removing `CommonsApplication`, `spring-boot-devtools`, and mandatory `spring-boot-starter-webflux` / Netty transitive baggage. Purges committed `private.key.pgp.enc`, `gradle.properties.enc`, and CircleCI OpenSSL MD5-KDF scripts; fixes dynamic `version` (`2.0.0-SNAPSHOT` fallback), POM `scm`, and `publishing.repositories` placement. | Signing keys and Maven Central Portal credentials are injected strictly at release time via CI secret environment variables and are never stored (encrypted or plaintext) in Git. |
| **6** | **Zero PII / Token Leakage & Reproducible TDD/VAPT Verification** | Eliminates `e.printStackTrace()` and raw JWT/response-body logging across all classes, maps HTTP/JSON failures to typed exceptions without leaking tokens, replaces legacy personal-data test fixtures with synthetic RFC 2606 `@example.com` fixtures, clears `SecurityContextHolder` in `@AfterEach`, and enforces `>= 90%` instruction and `>= 85%` branch JaCoCo coverage plus automated OWASP VAPT tests. | Automated unit, WireMock HTTP contract, and VAPT suites must pass deterministically in any order (`./gradlew check javadoc`) without external network access. |

---

## 2. Actors & Consumers

| Actor / Consumer | Scope | Interaction / Mechanism | Primary Responsibilities |
| :--- | :--- | :--- | :--- |
| **Sibling Spring Boot 3.3 Microservices** | Servlet WebMVC / OAuth2 Resource Server | Imports `com.techsophy:awgment-commons:2.0.0`, auto-configures `AwgmentActiveUserFilter`, `AwgmentTokenContext`, `AccountProfileClient`, `AclEvaluator` | Enforces fail-closed `awgment_status == ACTIVE` on human requests, fetches current user profile (`/accounts/v2/users/me`), and evaluates ACL rules (`/accounts/v2/acl/{id}/evaluate`). |
| **Authorized Service Accounts** | Client-Credentials OAuth2 Clients | Presents `Jwt` with verified `client_id == azp` in allowlist | Bypasses human `awgment_status` gatekeeper; invokes delegated `/accounts/v2/acl/{id}/evaluate-for-subject` with authoritative `context` and `subjectUserId`. |
| **Library Maintainer / CI Pipeline** | Gradle `8.10.2` / GitHub Actions | Runs `./gradlew check javadoc`, tag-gated Maven Central Portal publish | Enforces TDD (`>= 90%` instruction, `>= 85%` branch JaCoCo coverage), zero-secret hygiene, Javadoc quality, and signed artifact publishing. |
| **Platform Security / AppSec Engineers** | VAPT & Compliance Verification | Runs `*VaptTest` suite and reviews dependency/supply-chain hygiene | Verifies defenses against cross-thread identity leakage, service-account spoofing, path traversal, ACL `context` tampering, query injection, and OWASP API Top 10 vectors. |

---

## 3. Normative Public API, v2 Wire Contracts & SemVer Compatibility (`2.0.0`)

### 3.1 Upstream `awgment-app-account` v2 Endpoints Consumed

| Endpoint | Request Contract | Response Contract | Error & Security Contract |
| :--- | :--- | :--- | :--- |
| **`GET /accounts/v2/users/me`** | `Authorization: Bearer <jwt>`, `Accept: application/json` | Flat `UserProfile` JSON (`id`, `keycloakSub`, `userName`, `emailId`, `firstName`, `lastName`, `mobileNumber`, `department`, `locale`, `timezone`, `selfServicePreferences`, `attributes`, `identitySource`, `idpAlias`, `provisioningMode`, `status`, `desiredRoles`, `desiredGroups`, `syncStatus`, `version`, `createdAt`, `updatedAt`) | RFC 7807 `ProblemDetail` (`401`/`403`/`404`/`5xx`); resolved strictly by JWT `sub` on server; zero legacy `ResponseBaseModel` or `userData` wrapper. |
| **`POST /accounts/v2/acl/{id}/evaluate`** | `Authorization: Bearer <jwt>`, `Content-Type: application/json`, body `{ "context": { ... } }` (validated non-null `Map`) | `AclEvaluationResult` JSON (`name`, `read`, `update`, `delete` each holding `AclDecision { decision, effectiveAllowed, additionalDetails }`) | URI path parameter `{id}` validated and URI-encoded; `effectiveAllowed` defaults fail-closed (`decision.equalsIgnoreCase("allow")`). |
| **`POST /accounts/v2/acl/{id}/evaluate-for-subject`** | Service-account `Authorization: Bearer <jwt>`, body `{ "subjectUserId": "<snowflakeId>", "context": { ... } }` | `AclEvaluationResult` JSON evaluated as `subjectUserId` using the caller's authoritative `context` | Requires verified service-account caller with `awgment-acl-evaluate-delegated`; rejects invalid `aclId` or blank `subjectUserId` client-side. |
| **RFC 7807 `ProblemDetail` Errors** | `Accept: application/problem+json` / `application/json` | Standard Spring `ProblemDetail` (`type`, `title`, `status`, `detail`, `instance`, optional `errorCode`) | Parsed cleanly into typed `AccountClientException` / `AclEvaluationException` preserving HTTP status and safe `errorCode` without logging bearer tokens. |

### 3.2 Public Java 21 API Contract (`com.techsophy.tsf.commons.*`)

| Package & Type | Kind | Signature / Contract Summary | Key Behavior & Guarantees |
| :--- | :--- | :--- | :--- |
| `commons.security.AwgmentTokenContext` | Class / Component | `currentJwt()`, `getToken()`, `getIssuer()`, `getSubject()`, `getUsername()`, `getUserId()`, `getTenantId()`, `getAwgmentStatus()`, `getClientRoles(String clientId)` | Stateless extraction from `SecurityContextHolder`; never returns `"null"` string for missing claims; never uses `ThreadLocal` caching. |
| `commons.security.ServiceAccountPrincipalDetector` | Class / Component | `isVerifiedServiceAccount(Jwt)`, `verifiedClientId(Jwt)` | Enforces `client_id` & `azp` non-blank, `client_id.equals(azp)`, and `azp` membership in configured allowlist. |
| `commons.security.AwgmentActiveUserFilter` | `OncePerRequestFilter` | Blocks non-service-account human JWTs unless `awgment_status == "ACTIVE"`; configurable excluded paths | Emits HTTP `403` `application/problem+json` (`ACCESS_PENDING_APPROVAL` / `ACCESS_REJECTED` / `ACCESS_DISABLED`) + strict OWASP security headers. |
| `commons.security.TenantIdValidator` & `AwgmentJwtValidator` | Utility / Validator | `validateTenantId(String)`, `extractTenantFromIssuer(String expectedPrefix, String issuer)`, `hasRequiredAudience(Jwt, String audience)` | Enforces `^[a-z][a-z0-9_]{1,49}$` + reserved denylist (`public`, `master`, `platform`, `information_schema`, `admin`, `system`, `^pg_.*`) + exact issuer/audience checks. |
| `commons.user.AccountProfileClient` & `UserProfile` | Interface / Impl / `record` | `UserProfile getCurrentUser()`, `UserProfile getCurrentUser(String bearerToken)` | Calls `GET /accounts/v2/users/me` via `RestClient` with bounded timeouts; returns immutable `UserProfile` record with defensive copies. |
| `commons.user.UserDetails` *(modernized)* | Class / Deprecated-bridge | `getToken()`, `getIssuer()`, `getTokenUsername()`, `getUserId()`, `getUserProfile()` | Refactored to delegate to `AwgmentTokenContext` and `AccountProfileClient`; removes `USER_ID` `ThreadLocal` and `e.printStackTrace()`. |
| `commons.acl.AclEvaluator`, `AclDecision`, `AclEvaluationResult` | Interface / Impl / `record`s | `getRead(aclId, context)`, `getUpdate(...)`, `getDelete(...)`, `evaluateAcl(aclId, token, context)`, `evaluateForSubject(aclId, subjectUserId, token, context)` | Forwards non-null `context`, validates `aclId` & `subjectUserId`, uses URI template variables, and adds `boolean effectiveAllowed()` (`"allow"` only). |
| `commons.query.Filters`, `CompositeFilter`, `FilterOperation`, `QueryBuilder` | AST Classes / Interfaces | `buildAndQuery(builder)`, `buildOrQuery(builder)`, `validateFields(Set<String> allowedFields)`, `LikeOperation.escapedLike()` | Null-safe stream handling, explicit `AND`/`OR` composition, strict Jackson deserialization, field allowlist enforcement, wildcard escaping. |
| `commons.config.AwgmentCommonsAutoConfiguration` & `AwgmentCommonsProperties` | Spring Boot 3 AutoConfig | Conditional `@AutoConfiguration` registering `RestClient`, security helpers, and optional `AwgmentActiveUserFilter` under `awgment.commons.*` | Configures connect/read timeouts, gateway base URL, service-account client allowlist, trusted client ID, and filter opt-in/opt-out. |
| `commons.user.*` / `commons.acl.*` Exceptions | `RuntimeException`s | `AccountClientException`, `AclEvaluationException`, modernized `UserDetailsNotFoundException` (with getters, `serialVersionUID`, `ProblemDetail` metadata, and cause preservation) | Never exposes raw bearer tokens or stack traces to stdout/stderr. |

### 3.3 SemVer & Dual-Track Migration Note (`0.1.6` → `2.0.0`)

Upgrading from Java 11 / Spring Boot 2.6.7 (`/accounts/v1`, `ResponseBaseModel`, `UserFormDataDefinition`) to Java 21 / Spring Boot 3.3.5 / Jakarta EE (`/accounts/v2`, flat `record` DTOs, stateless `AwgmentTokenContext`) is a **major breaking release** bumped to **`2.0.0`** (with default `2.0.0-SNAPSHOT` when `ORG_GRADLE_PROJECT_LIBRARY_VERSION` / `LIBRARY_VERSION` is unset). Per [MIGRATION_GUIDE.md §3.2](../MIGRATION_GUIDE.md), legacy Spring Boot 2.x microservices that cannot immediately jump to Java 21 / Boot 3.3 can optionally adopt a separate `1.x-v2-bridge` release track, while all modernized Spring Boot 3.3 services adopt `com.techsophy:awgment-commons:2.0.0`.

---

## 4. High-Level Use Case Map

```mermaid
flowchart LR
    SiblingSvc["Sibling Boot 3.3 Services"]
    ServiceAcct["Authorized Service Accounts"]
    Maintainer["Maintainer and CI Pipeline"]
    SecurityEng["Platform Security and AppSec"]

    subgraph Build["Domain 1: Build, Packaging and Supply Chain"]
        UC_BLD["UC-BLD-01..03: Secret Purge, Boot 3 BOM, CI"]
    end

    subgraph Security["Domain 2: Stateless JWT and Fail-Closed Filter"]
        UC_SEC["UC-SEC-01..04: No ThreadLocal, SA Detector, Active Filter, Tenant/JWT"]
    end

    subgraph UserClient["Domain 3: Account v2 Profile Client"]
        UC_USR["UC-USR-01..02: RestClient /users/me, Records, ProblemDetail"]
    end

    subgraph AclClient["Domain 4: ACL v2 Client and AutoConfig"]
        UC_ACL["UC-ACL-01..03: Context Fix, Delegated Eval, Boot 3 AutoConfig"]
    end

    subgraph QueryAst["Domain 5: Hardened Query Filter AST"]
        UC_QRY["UC-QRY-01..02: Null-Safe AND/OR AST, Allowlist and Wildcard Guard"]
    end

    subgraph Quality["Domain 6: TDD, VAPT Suite and Docs"]
        UC_QA["UC-QA-01..03: WireMock TDD, OWASP VAPT, Javadoc and README"]
    end

    SiblingSvc --> UC_SEC
    SiblingSvc --> UC_USR
    SiblingSvc --> UC_ACL
    SiblingSvc --> UC_QRY
    ServiceAcct --> UC_SEC
    ServiceAcct --> UC_ACL
    SecurityEng --> UC_SEC
    SecurityEng --> UC_QA
    Maintainer --> UC_BLD
    Maintainer --> UC_QA
```

---

## 5. Detailed Use Cases (`17` Total across `6` Domains)

---

### Domain 1: Build Modernization, Library Packaging & Supply-Chain Security (`UC-BLD` — 3 Use Cases)

#### `UC-BLD-01`: Purge Committed Encrypted PGP Keys, Credentials & Legacy Secrets Hygiene
* **Actor:** Platform Security Engineer / Maintainer
* **Main Flow:**
  1. Removes `private.key.pgp.enc` and `gradle.properties.enc` from `modernize/v2-java21-sdk` (flagging any previously committed PGP keypair or OSSRH credentials from `legacy-v1-baseline` as retired).
  2. Updates `.gitignore` to ignore `.DS_Store`, `*.pgp`, `*.gpg`, `*.enc`, `gradle.properties`, `.env`, `.gradle/`, and `build/`.
  3. Configures `signing` in `build.gradle` to read in-memory ASCII-armored keys exclusively from CI environment variables (`ORG_GRADLE_PROJECT_signingKey`, `ORG_GRADLE_PROJECT_signingPassword`) and require signing only for non-local release publications (`signing.required`).

#### `UC-BLD-02`: Upgrade to `java-library`, Gradle `8.10.2`, Java 21 Toolchain & Spring Boot `3.3.5` BOM
* **Actor:** Maintainer / Build System
* **Main Flow:**
  1. Upgrades Gradle wrapper (`gradle-wrapper.properties`, `gradle-wrapper.jar`, `gradlew`) to `8.10.2`.
  2. Replaces `org.springframework.boot` plugin with `java-library` + `io.spring.dependency-management` importing `org.springframework.boot:spring-boot-dependencies:3.3.5`, configures Java 21 toolchain (`JavaLanguageVersion.of(21)`), removes `CommonsApplication.java`, removes `spring-boot-devtools`, and drops mandatory `spring-boot-starter-webflux` / Netty runtime dependencies in favor of `spring-web` (`RestClient`), `spring-security-oauth2-resource-server`, `spring-security-oauth2-jose`, and `jakarta.servlet-api` (`compileOnly`/optional).
  3. Fixes `build.gradle` defects: defaults `version` safely (`2.0.0-SNAPSHOT` when env var unset, avoiding `NPE` in `version.endsWith('SNAPSHOT')`), moves `repositories` inside `publishing { ... }`, fixes POM `scm` placement, removes duplicate `test` blocks, updates JaCoCo syntax (`xml.required = true`, `html.required = true`), and enforces `>= 0.90` instruction and `>= 0.85` branch coverage.
  4. Upgrades test dependencies to JUnit 5 (via Spring Boot 3.3.5 BOM), Mockito 5, and WireMock `3.x` (`org.wiremock:wiremock-standalone`).

#### `UC-BLD-03`: Modernize CI Workflow (GitHub Actions) & Tag-Gated Maven Central Portal Publishing
* **Actor:** CI Pipeline / Release Engineer
* **Main Flow:**
  1. Retires `.circleci/config.yml` (`cimg/openjdk:11.0.11`, OpenSSL `-aes-256-cbc -k` MD5 KDF decryption, broken `git tag | tail -1`, and retired `s01.oss.sonatype.org` URLs).
  2. Adds `.github/workflows/ci.yml` on Temurin JDK 21 executing `./gradlew check javadoc` on PRs and pushes to `main` / `modernize/v2-java21-sdk`, plus secret-hygiene verification.
  3. Configures tag-gated release publishing to Maven Central Portal / `publishToMavenLocal` without exposing credentials or auto-releasing untagged snapshot commits.

---

### Domain 2: Stateless JWT Security, Service-Account Detection & Fail-Closed Admission (`UC-SEC` — 4 Use Cases)

#### `UC-SEC-01`: Stateless JWT Principal & Claim Extraction (Eliminate `ThreadLocal` & `String.valueOf(null)` Bugs)
* **Actor:** Sibling Spring Boot 3.3 Microservice
* **Main Flow:**
  1. Removes `private static final ThreadLocal<String> USER_ID` from `UserDetails` and introduces `AwgmentTokenContext` as the primary stateless helper reading strictly from `SecurityContextHolder.getContext().getAuthentication()`.
  2. Rejects unauthenticated, `null`, or `AnonymousAuthenticationToken` contexts cleanly (`Optional.empty()` on safe accessors; explicit `SecurityException` / `UserDetailsNotFoundException` when required).
  3. Fixes `String.valueOf(null)` bugs in `getIssuer()` and `getUserId()` so missing/blank claims return `Optional.empty()` rather than `"null"`; fixes `PREFERED_USERNAME` typo to `PREFERRED_USERNAME = "preferred_username"`.
  4. Eliminates all `e.printStackTrace()` calls, replacing with debug/warn SLF4J logging that never logs raw JWTs or sensitive headers.

#### `UC-SEC-02`: Unforgeable Service-Account Detection (`ServiceAccountPrincipalDetector`)
* **Actor:** Sibling Microservice / Authorized Service Account
* **Main Flow:**
  1. Inspects `Jwt` claims `client_id` and `azp` (`Objects.requireNonNull` on configured properties/allowlist).
  2. Returns verified client ID **only** when both `client_id` and `azp` are non-blank strings, `client_id.equals(azp)`, and `azp` is present in the explicitly configured `allowedServiceAccountClients` set.
  3. Rejects human tokens attempting spoofing via `preferred_username: "service-account-*"`, missing `client_id`, mismatched `client_id`/`azp`, or unallowlisted `azp`.

#### `UC-SEC-03`: Sibling-Service Fail-Closed `awgment_status == ACTIVE` Admission Filter (`AwgmentActiveUserFilter`)
* **Actor:** Sibling Spring Boot 3.3 Microservice
* **Main Flow:**
  1. Executes as a `OncePerRequestFilter` after Spring Security JWT authentication on sibling services.
  2. Permits configured public/actuator health routes and requests authenticated as verified service accounts via `ServiceAccountPrincipalDetector`.
  3. For all human `JwtAuthenticationToken` requests, inspects `jwt.getClaimAsString("awgment_status")` and rejects requests where the claim is missing, blank, or not `"ACTIVE"` (`PENDING_APPROVAL`/`null` -> `403 ACCESS_PENDING_APPROVAL`, `REJECTED` -> `403 ACCESS_REJECTED`, `DISABLED` -> `403 ACCESS_DISABLED`) using RFC 7807 `ProblemDetail` JSON and strict OWASP security response headers (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Cache-Control: no-store`, `Content-Security-Policy`, `Referrer-Policy`, `Permissions-Policy`).

#### `UC-SEC-04`: Tenant ID Validation, Exact `iss`/`aud` Verification & Stateless Single-Client Role Extraction
* **Actor:** Sibling Microservice / Security Layer
* **Main Flow:**
  1. `TenantIdValidator` validates tenant identifiers against `^[a-z][a-z0-9_]{1,49}$` (max 50 chars) and the reserved schema denylist (`public`, `master`, `platform`, `information_schema`, `admin`, `system`, `^pg_.*`), preventing SQL/schema injection.
  2. `AwgmentJwtValidator` extracts the tenant from `iss` using an exact configured realm prefix + `/realms/<tenantId>` match (blocking SSRF `@`-authority tricks and foreign-domain prefixes) and enforces required `aud` claim membership (`awgment-account` / configured service audience).
  3. Extracts roles statelessly from the single trusted client inside `resource_access.<trustedClient>.roles` (never merging arbitrary third-party client roles or triggering per-request `/userinfo` calls).

---

### Domain 3: Account v2 Profile Client & Immutable DTOs (`UC-USR` — 2 Use Cases)

#### `UC-USR-01`: Modernize Account Profile Client (`GET /accounts/v2/users/me`) with Spring `RestClient` & Bounded Timeouts
* **Actor:** Sibling Microservice
* **Main Flow:**
  1. Replaces blocking `WebClient.builder().build()...blockOptional()` with an injected/configured Spring 6 `RestClient` backed by `JdkClientHttpRequestFactory` / `SimpleClientHttpRequestFactory` with explicit connect and read timeouts (`awgment.commons.connect-timeout`, `awgment.commons.read-timeout`).
  2. Calls `GET {gatewayUrl}/accounts/v2/users/me` with `Authorization: Bearer <token>` and `Accept: application/json`, resolving the user strictly via the caller's validated JWT `sub`.
  3. Parses RFC 7807 `ProblemDetail` error responses (`4xx`/`5xx`) and transport/timeout exceptions into `AccountClientException` / `UserDetailsNotFoundException` without printing stack traces or logging bearer tokens.

#### `UC-USR-02`: Immutable Java 21 `record` DTOs for `UserProfile` & RFC 7807 `ProblemDetail` Errors
* **Actor:** Sibling Microservice / SDK Consumer
* **Main Flow:**
  1. Defines immutable `UserProfile` Java 21 `record` matching `awgment-app-account` v2 `UserResponse` (`id`, `keycloakSub`, `userName`, `emailId`, `firstName`, `lastName`, `mobileNumber`, `department`, `locale`, `timezone`, `selfServicePreferences`, `attributes`, `identitySource`, `idpAlias`, `provisioningMode`, `status`, `desiredRoles`, `desiredGroups`, `syncStatus`, `version`, `createdAt`, `updatedAt`) with defensive immutable copies in its compact constructor.
  2. Removes legacy FormIO `UserFormDataDefinition`, `ResponseBaseModel`, and unsafe `UserData(Map)` (`String.valueOf(null)` / unchecked `(List<String>)` casts).
  3. Hardens `UserDetailsNotFoundException` and introduces `AccountClientException` / `AclEvaluationException` with explicit `serialVersionUID`, `HttpStatusCode`, `errorCode`, safe `ProblemDetail` fields, getters, and preserved exception cause.

---

### Domain 4: Fine-Grained ACL v2 Evaluation Client & Auto-Configuration (`UC-ACL` — 3 Use Cases)

#### `UC-ACL-01`: Fix Dropped `context` Bug & Modernize Direct ACL Evaluation (`POST /accounts/v2/acl/{id}/evaluate`)
* **Actor:** Sibling Microservice
* **Main Flow:**
  1. Fixes the legacy `ACLEvaluatorImpl` defect (`Collections.singletonMap("context", new HashMap<>())`) so the caller-provided `context` map is actually serialized and forwarded (`context == null` normalized to `Map.of()`).
  2. Validates `aclId` (non-blank, safe identifier pattern `^[a-zA-Z0-9_-]{1,64}$`, rejecting `../`, `?`, `#`, whitespace, and control characters) and binds `{id}` via `RestClient` URI template variables (`uri("/accounts/v2/acl/{id}/evaluate", aclId)`) to prevent path traversal.
  3. Targets `/accounts/v2/acl/{id}/evaluate`, parses `AclEvaluationResult` directly (no `ResponseBaseModel` wrapper), and provides `AclDecision.effectiveAllowed()` returning `true` **only** when `"allow".equalsIgnoreCase(decision)` (fail-closed for `"deny"`, `"undefined"`, or `null`).

#### `UC-ACL-02`: Support Delegated On-Behalf-Of ACL Evaluation (`POST /accounts/v2/acl/{id}/evaluate-for-subject`)
* **Actor:** Authorized Service Account (`awgment-acl-evaluate-delegated`)
* **Main Flow:**
  1. Exposes `evaluateForSubject(String aclId, String subjectUserId, Map<String, ?> context)` and `evaluateForSubject(String aclId, String subjectUserId, String token, Map<String, ?> context)` on `AclEvaluator`.
  2. Validates non-blank `aclId` and numeric/Snowflake `subjectUserId`, serializes `{ "subjectUserId": ..., "context": ... }`, and calls `POST /accounts/v2/acl/{id}/evaluate-for-subject` using URI template path encoding and bounded timeouts.
  3. Propagates RFC 7807 `ProblemDetail` errors (e.g., `403` when subject is not `ACTIVE` or caller lacks `awgment-acl-evaluate-delegated`, `400 UNTRUSTED_ACL_CONTEXT`) as `AclEvaluationException`.

#### `UC-ACL-03`: Spring Boot 3 Auto-Configuration & Resilient Client Properties (`awgment.commons.*`)
* **Actor:** Sibling Spring Boot 3.3 Microservice
* **Main Flow:**
  1. Registers `AwgmentCommonsProperties` (`gatewayUrl`, `connectTimeout`, `readTimeout`, `security.serviceAccountClients`, `security.trustedClientId`, `security.expectedIssuerPrefix`, `security.requiredAudience`, `security.activeUserFilter.enabled`, `security.activeUserFilter.excludedPaths`).
  2. Provides `AwgmentCommonsAutoConfiguration` via `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` using `@ConditionalOnMissingBean` and `@ConditionalOnWebApplication` so sibling services get pre-configured beans automatically while retaining override flexibility.
  3. Validates non-blank `gatewayUrl` (`http`/`https` scheme) at startup when client beans are activated, sharing a single configured `RestClient` instance across `AccountProfileClient` and `AclEvaluator` (eliminating duplicate client instantiation).

---

### Domain 5: Hardened Query Filter AST (`UC-QRY` — 2 Use Cases)

#### `UC-QRY-01`: Harden `Filters` & `FilterOperation` AST (Null Safety, `buildOrQuery`, Composite Filters & Strict Deserialization)
* **Actor:** Sibling Microservice
* **Main Flow:**
  1. Makes `Filters.buildAndQuery(QueryBuilder<T>)` and new `Filters.buildOrQuery(QueryBuilder<T>)` null-safe (handling `null` / empty `operations` maps and `null` map values without `NullPointerException`, rejecting `null` `QueryBuilder` with `Objects.requireNonNull`).
  2. Adds `CompositeFilter` / `LogicalOperator` (`AND` / `OR`) support so nested `orQueries` and `andQueries` in `QueryBuilder<T>` are fully reachable from the AST.
  3. Hardens `FilterOperation` Jackson deserialization and field visibility (`private` fields on `InOperation` / `LikeOperation` with accessors, validating non-empty operator values and rejecting ambiguous `{}` objects).

#### `UC-QRY-02`: Field Allowlist Validation & `LikeOperation` Wildcard/Injection Escaping Guard
* **Actor:** Sibling Microservice / Security Layer
* **Main Flow:**
  1. Provides `Filters.validateFields(Set<String> allowedFields)` (and `validateFieldPattern`) rejecting unallowlisted, blank, or unsafe field names (`$where`, `..`, SQL/control chars) with `IllegalArgumentException`.
  2. Provides `LikeOperation.escapedSqlLike(char escapeChar)` and `LikeOperation.escapedRegexLiteral()` utilities escaping `%`, `_`, `\`, and regex metacharacters so downstream SQL/JPA `LIKE` or regex builders are protected from wildcard DoS / pattern injection.

---

### Domain 6: Exhaustive TDD, VAPT Security Suite & Documentation (`UC-QA` — 3 Use Cases)

#### `UC-QA-01`: Rewrite & Expand TDD Unit + WireMock HTTP Integration Suite (`>= 90%` Instruction / `>= 85%` Branch)
* **Actor:** Maintainer / CI Quality Gate
* **Main Flow:**
  1. Rewrites all legacy tests (`UserDetailsTest`, `ACLEvaluatorTest`, `FiltersTest`, etc.) using TDD-first discipline, eliminating commented-out mock stubs and order-dependent shared state, and enforcing `@AfterEach SecurityContextHolder.clearContext()`.
  2. Uses WireMock `3.x` to test real HTTP serialization/deserialization, Authorization/Accept/Content-Type headers, URI path encoding, `context` body forwarding, RFC 7807 `ProblemDetail` mapping, and connect/read timeout failures against `/accounts/v2/users/me`, `/accounts/v2/acl/{id}/evaluate`, and `/accounts/v2/acl/{id}/evaluate-for-subject`.
  3. Replaces all legacy personal-data fixtures with synthetic RFC 2606 `@example.com` values and achieves `>= 90%` instruction and `>= 85%` branch JaCoCo coverage (`./gradlew check`).

#### `UC-QA-02`: Automated OWASP API Top 10 VAPT & Concurrency Security Test Suite (`*VaptTest`)
* **Actor:** Platform Security / AppSec Engineer
* **Main Flow:**
  1. **Zero Cross-Thread Leakage (`API1` / Concurrency):** Runs concurrent platform and Java 21 virtual-thread stress tests across distinct users/tenants verifying zero identity cross-contamination.
  2. **Broken Auth & Spoofing (`API2` / `API5`):** Verifies `ServiceAccountPrincipalDetector` rejects `preferred_username: "service-account-*"`, mismatched `client_id`/`azp`, and unallowlisted `azp`; verifies `AwgmentActiveUserFilter` fails closed (`403` + OWASP headers) on missing, `PENDING_APPROVAL`, `REJECTED`, and `DISABLED` `awgment_status`.
  3. **SSRF, Path Traversal & Injection (`API7` / `API8` / `API10`):** Verifies `TenantIdValidator` and `AwgmentJwtValidator` block `@`-authority issuer tricks, reserved schema names, and wrong audiences; verifies `AclEvaluator` rejects `../`, `?`, `#`, and CRLF characters in `aclId`/`subjectUserId`; verifies `Filters` rejects unallowlisted fields and escapes `LikeOperation` wildcards; verifies zero token/stack-trace leakage.

#### `UC-QA-03`: Complete Javadoc, Developer `README.md`, Migration Guide & `publishToMavenLocal` Verification
* **Actor:** Developer / Downstream Service Integrator
* **Main Flow:**
  1. Documents all public interfaces, records, filters, auto-configuration properties, and exceptions with clean Javadoc passing `./gradlew javadoc` with zero errors/warnings.
  2. Rewrites `README.md` with: Gradle/Maven coordinates (`com.techsophy:awgment-commons:2.0.0`), Spring Boot 3.3 quickstart, `AwgmentActiveUserFilter` & `ServiceAccountPrincipalDetector` configuration, `AccountProfileClient` & `AclEvaluator` examples, `v1 -> v2` breaking migration notes, and local build/test commands.
  3. Verifies `./gradlew clean check javadoc publishToMavenLocal` exits `0` cleanly.

---

## 6. Decommissioned Legacy Assets & Defects Inventory (`legacy-v1-baseline`)

| Legacy Artifact / Defect (`awgment-commons` `0.1.6`) | Reason for Decommissioning / Remediation | Modernized Replacement |
| :--- | :--- | :--- |
| `private.key.pgp.enc` & `gradle.properties.enc` | Committed encrypted signing key & credentials decrypted via legacy `openssl enc -aes-256-cbc -k` (weak MD5 KDF) | Removed from Git; signing keys supplied solely via CI secret env vars when publishing; legacy keypair flagged retired |
| `.circleci/config.yml` (`cimg/openjdk:11.0.11`) | EOL Java 11 CI, lexicographic `git tag \| tail -1`, auto-releasing on untagged `main`, retired `s01.oss.sonatype.org` URLs | Replaced with `.github/workflows/ci.yml` on JDK 21 + tag-gated Maven Central Portal publishing |
| `build.gradle` + `gradle/wrapper/*` (`7.2`) + `CommonsApplication.java` | Gradle 7.2 incompatible with Java 21; `org.springframework.boot` plugin forced dummy `main` class in `acl` package & `devtools`; `version = null` NPE; `repositories` outside `publishing`; mandatory `webflux` for blocking calls; EOL `mockito-inline:2.7.21` | `java-library` + Spring Boot `3.3.5` BOM + Gradle `8.10.2` + Java 21 toolchain; `RestClient`; safe `2.0.0-SNAPSHOT` fallback; valid `publishing` + `scm`; JaCoCo `0.90`/`0.85` gates |
| `UserDetails.USER_ID` (`static ThreadLocal<String>`) & `String.valueOf(null)` | Uncleaned `ThreadLocal` leaks prior user's `userId` across pooled threads (cross-user/cross-tenant impersonation); `String.valueOf(null)` produces `"null"`; `e.printStackTrace()` leaks raw stack traces | Stateless `AwgmentTokenContext` (and modernized `UserDetails`) reading current `SecurityContextHolder` `Jwt`; proper `null` checks; SLF4J logging without tokens |
| `ACLEvaluatorImpl` (`new HashMap<>()`, raw URI concat, `/accounts/v1/acl/`) | Silently discarded caller `context` argument; concatenated raw `aclId` into URI (path-traversal risk); unbounded `.blockOptional()` without timeouts; hardcoded `/accounts/v1` | `AclEvaluator` using Spring 6 `RestClient`, URI template `{id}` + `aclId` regex validation, explicit connect/read timeouts, `/accounts/v2/acl/{id}/evaluate` & `evaluate-for-subject`, fail-closed `effectiveAllowed()` |
| `UserFormDataDefinition`, `ResponseBaseModel`, `UserData` | Coupled to retired FormIO wrapper (`userData`) and `/accounts/v1/users/loggedIn` envelope; unchecked `(List<String>)` casts & NPE on null map | Immutable Java 21 `record UserProfile` matching `v2` flat JSON + RFC 7807 `ProblemDetail` error mapping |
| `Filters` (`NPE`, unreachable `orQueries`) & `InOperation`/`LikeOperation` | NPE on null/empty `operations`; `QueryBuilder.orQueries` unreachable; no field allowlist or `LIKE` wildcard escaping | Null-safe `Filters` + `buildOrQuery` + `CompositeFilter`; field allowlist validator + `LikeOperation` escaping helpers |
| `UserDetailsTest` / `ACLEvaluatorTest` / `FiltersTest` | Three tests had commented-out stubs passing only via leaked `ThreadLocal`; `ACLEvaluatorTest` didn't verify request URI/body; no `@AfterEach` `SecurityContextHolder` reset; legacy personal-data test fixture | Rewritten TDD + WireMock 3 + `*VaptTest` security suite with isolated contexts and synthetic `@example.com` fixtures |

---

## 7. Complete Use Case Traceability Matrix (`17` Use Cases)

| Domain | Count | Use Case IDs | Primary Artifacts / Interfaces |
| :--- | :---: | :--- | :--- |
| **1. Build, Packaging & Supply Chain** | 3 | `UC-BLD-01` .. `UC-BLD-03` | `build.gradle`, `gradle-wrapper.properties`, `.gitignore`, `.github/workflows/ci.yml` |
| **2. Stateless JWT & Fail-Closed Admission** | 4 | `UC-SEC-01` .. `UC-SEC-04` | `AwgmentTokenContext`, `UserDetails`, `ServiceAccountPrincipalDetector`, `AwgmentActiveUserFilter`, `TenantIdValidator`, `AwgmentJwtValidator` |
| **3. Account v2 Profile Client & DTOs** | 2 | `UC-USR-01` .. `UC-USR-02` | `AccountProfileClient`, `UserProfile`, `AccountClientException`, `UserDetailsNotFoundException` |
| **4. ACL v2 Evaluation & Auto-Config** | 3 | `UC-ACL-01` .. `UC-ACL-03` | `AclEvaluator`, `AclDecision`, `AclEvaluationResult`, `AclEvaluationException`, `AwgmentCommonsAutoConfiguration`, `AwgmentCommonsProperties` |
| **5. Hardened Query Filter AST** | 2 | `UC-QRY-01` .. `UC-QRY-02` | `Filters`, `CompositeFilter`, `FilterOperation`, `InOperation`, `LikeOperation`, `QueryBuilder` |
| **6. TDD, VAPT Suite & Documentation** | 3 | `UC-QA-01` .. `UC-QA-03` | `*Test`, `*WireMockTest`, `*VaptTest`, JaCoCo gates, Javadoc, `README.md` |
| **Total** | **17** | | |

---

## 8. Mandatory Correctness, Security, Concurrency & Downstream Release Gate (`7` Acceptance Scenarios)

Every modernization deliverable on `modernize/v2-java21-sdk` MUST pass automated verification across all 7 scenarios before release sign-off:

1. **Zero-Secret, Library Packaging & Supply-Chain Hygiene Gate:** Repository check confirms zero `*.enc` key/credential files, clean `.gitignore`, no dummy `CommonsApplication` `main` class, no `spring-boot-devtools` or mandatory `webflux`/Netty runtime dependency, safe default `version`, valid POM XML (`scm` directly under `project`), and clean `java-library` JAR packaging.
2. **Stateless Identity & Zero Cross-Request / Virtual-Thread Leakage Gate:** Multi-threaded platform and Java 21 virtual-thread tests verify zero cross-request `userId` or `SecurityContext` leakage across reused threads, `Optional.empty()` (never `"null"`) for absent claims, and zero `e.printStackTrace()` or token-bearing log output.
3. **Unforgeable Service-Account & Fail-Closed `awgment_status` Admission Gate:** Security tests confirm `ServiceAccountPrincipalDetector` rejects `preferred_username: "service-account-*"` spoofing, mismatched `client_id`/`azp`, and unallowlisted `azp`; `AwgmentActiveUserFilter` blocks missing, `PENDING_APPROVAL`, `REJECTED`, and `DISABLED` human JWTs (`403` `ProblemDetail` + OWASP headers) while admitting `ACTIVE` human users and verified service accounts; `TenantIdValidator` and `AwgmentJwtValidator` block reserved schemas, malformed IDs, `@`-authority `iss` tricks, and missing `aud`.
4. **Account v2 Profile & RFC 7807 Error Contract WireMock Gate:** WireMock tests confirm `AccountProfileClient` hits `GET /accounts/v2/users/me` with `Bearer` token, deserializes flat `UserProfile` fields (`attributes`, `identitySource`, `status`, `version`), maps RFC 7807 `ProblemDetail` `4xx`/`5xx` payloads to `AccountClientException`, and enforces configured connect/read timeouts.
5. **Direct & Delegated ACL v2 Context Forwarding, Path-Traversal Rejection & Fail-Closed `effectiveAllowed` Gate:** WireMock tests confirm `AclEvaluator` calls `POST /accounts/v2/acl/{id}/evaluate` and `evaluate-for-subject` with the exact caller-supplied `context` map (non-empty) and `subjectUserId`, rejects `../`, `?`, `#`, and CRLF in `aclId`/`subjectUserId` before making HTTP calls, enforces `effectiveAllowed() == true` strictly for `"allow"` (fail-closed on `"deny"`/`"undefined"`/`null`), and honors bounded timeouts.
6. **Hardened Query AST (`AND`/`OR`, Null-Safety, Field Allowlist & Wildcard Escaping) Gate:** Tests confirm `Filters` handles `null`/empty maps safely, executes `buildAndQuery`, `buildOrQuery`, and nested `CompositeFilter` ASTs, rejects unallowlisted fields and empty `{}` JSON payloads, and escapes `%`, `_`, `\`, and regex metacharacters in `LikeOperation`.
7. **TDD Coverage, VAPT Suite, Javadoc, `README.md` & `publishToMavenLocal` Gate:** `./gradlew clean check javadoc publishToMavenLocal` exits `0` with zero Javadoc warnings, zero skipped or order-dependent tests, zero real PII in fixtures, `>= 90%` instruction and `>= 85%` branch JaCoCo coverage, and complete `README.md` v2 documentation.
