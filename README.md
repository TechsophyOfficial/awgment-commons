# awgment-commons

Shared Java library for Awgment microservices. It gives every service the same way to:

- read **who is calling** from the JWT of the current request
- let only **active users** and known service accounts in
- fetch the caller's **profile** and evaluate **ACLs** in the account service
- turn a JSON **filter** into a database query

It needs Java 21 and Spring Boot 3.3 (servlet stack). For Java 11 and Spring Boot 2, stay on `0.1.6`.
Upgrading? See [Migrating from 0.1.6](#migrating-from-016).

## Quick start

```groovy
dependencies {
    implementation 'com.techsophy:awgment-commons:2.0.0'
    implementation 'org.springframework.boot:spring-boot-starter-web'
    implementation 'org.springframework.boot:spring-boot-starter-oauth2-resource-server'
}
```

```xml
<dependency>
  <groupId>com.techsophy</groupId>
  <artifactId>awgment-commons</artifactId>
  <version>2.0.0</version>
</dependency>
```

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          # The keys that sign the tokens of this service's realm.
          jwk-set-uri: https://idp.example.com/realms/acme/protocol/openid-connect/certs

awgment:
  commons:
    gateway-url: https://gateway.example.com
    security:
      expected-issuer-prefix: https://idp.example.com
      required-audience: orders
      trusted-client-id: orders
      service-account-clients: billing-service
      active-user-filter:
        excluded-paths: /actuator/health/**
```

Spring Boot registers everything else. Inject what you need:

```java
@RestController
class OrderController {

    private final AwgmentTokenContext token;
    private final AccountProfileClient profiles;
    private final AclEvaluator acls;

    OrderController(AwgmentTokenContext token, AccountProfileClient profiles, AclEvaluator acls) {
        this.token = token;
        this.profiles = profiles;
        this.acls = acls;
    }

    @GetMapping("/orders/{id}")
    String order(@PathVariable String id) {
        if (!acls.getRead("1587718519592075264", null).isAllowed()) {
            throw new AccessDeniedException("No read access");
        }
        return "Order " + id + " for " + profiles.getCurrentUser().firstName()
                + " of tenant " + token.getTenantId().orElseThrow();
    }
}
```

## Settings

All settings start with `awgment.commons`.

| Setting | Default | Meaning |
| :--- | :--- | :--- |
| `gateway-url` | none | Base URL of the gateway. Without it, the account and ACL clients are not registered. |
| `connect-timeout` | `2s` | Longest wait for a connection. |
| `read-timeout` | `5s` | Longest wait for the start of an answer, and again for the rest of it. |
| `security.expected-issuer-prefix` | none | Base URL of the identity provider, without `/realms/...`. Needed for tenant IDs. |
| `security.required-audience` | none | Audience every token must contain. Needs `expected-issuer-prefix`. |
| `security.trusted-client-id` | none | Client whose roles `getTrustedClientRoles()` returns. |
| `security.service-account-clients` | empty | Client IDs accepted as service accounts. |
| `security.active-user-filter.enabled` | `true` | Whether only active users are let in. |
| `security.active-user-filter.excluded-paths` | empty | Path patterns that skip the check. |

> [!IMPORTANT]
> Set both `expected-issuer-prefix` and `required-audience` in every service. Without them, this library does **not**
> check a token's issuer and audience. Setting only one of the two stops the application at startup.

Every bean gives way to one that the application defines.

## Security

### Who gets in

The filter runs directly after Spring Security, on every request with a JWT.

| Token | Result |
| :--- | :--- |
| `awgment_status` is exactly `ACTIVE` | Passes |
| Service account: `client_id` equals `azp` and is listed in `service-account-clients` | Passes |
| `awgment_status` is `REJECTED` | `403 ACCESS_REJECTED` |
| `awgment_status` is `DISABLED` | `403 ACCESS_DISABLED` |
| Anything else, also a missing status | `403 ACCESS_PENDING_APPROVAL` |
| No JWT | Passes; your own Spring Security rules decide |

Refusals are RFC 7807 problem documents. The status comes from the token, so disabling a user takes effect when their
access token expires.

Usernames such as `service-account-x` prove nothing, because users can choose them. To recognise a service in your own
code, use `ServiceAccountPrincipalDetector.isVerifiedServiceAccount(jwt)`.

### Reading the identity

`AwgmentTokenContext` reads the current request every time and stores nothing, so it is safe with virtual threads.
Missing claims give `Optional.empty()`, never the text `"null"`.

```java
Optional<String> tenant = token.getTenantId();
Optional<String> userId = token.getUserId();
Set<String> roles = token.getTrustedClientRoles();
```

- `getUsername()` is for display only. Never base a decision on it.
- Threads that you start yourself have no identity. Read what you need first and pass it on.

### Own `JwtDecoder`

Spring Boot adds `AwgmentJwtValidator` to the decoder it creates. If you define your own `JwtDecoder`, add the validator
yourself, otherwise issuer and audience are not checked:

```java
@Bean
JwtDecoder jwtDecoder(AwgmentJwtValidator awgmentRules) {
    var decoder = NimbusJwtDecoder.withJwkSetUri("https://idp.example.com/realms/acme/protocol/openid-connect/certs").build();
    decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), awgmentRules));
    return decoder;
}
```

## Account service

### Profile

```java
UserProfile me = profiles.getCurrentUser();
UserProfile other = profiles.getCurrentUser(bearerToken);
```

### ACLs

```java
AclEvaluationResult result = acls.evaluateAcl(aclId, null);
if (result.update().isAllowed()) {
    // ...
}
```

Only `allow` permits access. `deny`, `undefined` and missing decisions do not. `getRead`, `getUpdate` and `getDelete`
each send a request; call `evaluateAcl` once if you need several.

| Caller | Method | Authority needed in the account service |
| :--- | :--- | :--- |
| User | `evaluateAcl(aclId, null)` | none |
| Service, with context | `evaluateAcl(aclId, context)` | `awgment-acl-evaluate-context` |
| Service, for a user | `evaluateForSubject(aclId, userId, context)` | `awgment-acl-evaluate-delegated` |

The account service answers `400 UNTRUSTED_ACL_CONTEXT` if a **user's** token comes with a non-empty context.

### Errors

| Exception | When |
| :--- | :--- |
| `AccountClientException` | A profile call failed |
| `UserDetailsNotFoundException` | The service answered that there is no such user |
| `AclEvaluationException` | An ACL call failed; treat it as access denied |
| `IllegalArgumentException` | A malformed ID or token; nothing was sent |
| `SecurityException` | The current request has no JWT |

The first three share `getStatus()`, which is empty when there was no answer, and `getErrorCode()`: the code of the
account service, `HTTP_<status>`, `ACCOUNT_SERVICE_UNREACHABLE`, `ACCOUNT_SERVICE_TIMEOUT` or
`INVALID_ACCOUNT_SERVICE_RESPONSE`. Messages never contain the token.

A user whom the account service does not know yet can also be answered with `403 ACCESS_PENDING_APPROVAL`, so do not rely
on `UserDetailsNotFoundException` alone.

## Filters

```json
{
  "operations": {"status": {"equals": "OPEN"}, "priority": {"gte": 3}},
  "groups": [{"operator": "OR", "operations": {"title": {"like": "login"}, "city": {"in": ["Pune", "Hyderabad"]}}}]
}
```

A condition has one kind of operator: `equals`, `in`, `like`, or any of `lt`, `lte`, `gt` and `gte` together. Unknown,
empty and mixed operators are refused.

```java
@PostMapping("/orders/search")
List<Order> search(@RequestBody Filters filters) {
    filters.validateFields(Set.of("status", "priority", "title", "city"));
    return repository.find(filters.buildAndQuery(new SqlQueryBuilder()));
}
```

> [!WARNING]
> Always call `validateFields` first. Callers choose the field names, and without the check they can search by any field.
> It throws `IllegalArgumentException`, which you should answer with `400`.

You write the `QueryBuilder<T>` for your database. It must:

- **bind values as parameters**, never put them into the query text
- use `LikeOperation.escapedLike()` for `LIKE ? ESCAPE '\'`, `escapedSqlLike(char)` for another escape character, or
  `escapedRegexLiteral()` for regular expressions. `getLike()` returns the raw text.
- decide what a filter **without conditions** means: `andQueries` and `orQueries` then get an empty list

## Migrating from 0.1.6

Version 2 is a breaking release.

### Before you deploy

1. Move the service to Java 21 and Spring Boot 3.3.
2. Make sure that the account service offers `/accounts/v2`.
3. **List your service accounts** in `service-account-clients`. The filter is on by default and refuses all others.
4. Check that user tokens contain `awgment_status`. Without it, every user gets a `403`. You can switch the filter off
   with `active-user-filter.enabled: false` until they do.
5. **Check every ACL call that passes a context.** Version 1 silently dropped it. Version 2 sends it, and the account
   service refuses it from users.

### Code changes

| 0.1.6 | 2.0.0 |
| :--- | :--- |
| `new UserDetails(gatewayUrl)` | Inject `UserDetails`, or better `AwgmentTokenContext` and `AccountProfileClient` |
| `UserDetails.getUserDetails()` returning `UserFormDataDefinition` | `UserDetails.getUserProfile()` returning `UserProfile` |
| `UserData.getGroups()`, `getRoles()` | `UserProfile.desiredGroups()`, `desiredRoles()` |
| `UserDetails.getUserId()` asks the account service if the claim is missing | Reads the claim only; otherwise use `profiles.getCurrentUser().id()` |
| `UserDetails.getTokenUsername()` throws without a login | Returns `Optional.empty()` |
| `UserDetails.unload()` | Remove the call; nothing is stored any more |
| `new ACLEvaluatorImpl(gatewayUrl)`, `ACLEvaluation` | Inject `AclEvaluator` |
| `evaluateACL(aclId, token, context)` returning `ACLValidate` | `evaluateAcl(aclId, token, context)` returning `AclEvaluationResult` |
| `"allow".equals(decision.getDecision())` | `decision.isAllowed()` |
| `ACLConstants.getALLOW()`, `getDENY()` | `AclDecision.ALLOW`, `DENY` |
| `WebClientResponseException` from ACL calls | `AclEvaluationException` |
| `UtilsConstants.PREFERED_USERNAME` | `AwgmentTokenContext.PREFERRED_USERNAME` |
| `ResponseBaseModel` | Removed; version 2 of the account service has no envelope |
| `Filters` JSON with extra or mixed operators | Refused with an error |

WebFlux and Commons Lang no longer come with this library. Add them yourself if your service uses them.

## Development

You need JDK 21, and no credentials.

| Command | What it does |
| :--- | :--- |
| `./gradlew check` | Runs all tests and requires 90% instruction and 85% branch coverage |
| `./gradlew test --tests '*VaptTest'` | Runs only the security tests |
| `./gradlew test -PtestSeed=<seed>` | Repeats a test order; the seed is printed on each run |
| `./gradlew javadoc` | Builds the API documentation; warnings are errors |
| `./gradlew publishToMavenLocal` | Installs `2.0.0-SNAPSHOT` in `~/.m2` |

- Tests run in random order and may not be skipped.
- Use made-up data only, with addresses at `example.com`.
- Pushing a tag such as `v2.0.0` uploads a signed release to the Maven Central Portal, where a maintainer has to release
  it. Nothing else publishes.

[USE_CASES.md](USE_CASES.md) holds the full specification of version 2.

## License

[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0.txt)
