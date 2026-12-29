package com.techsophy.tsf.commons.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.http.server.PathContainer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Admits a human JWT only if its {@code awgment_status} claim is exactly {@code ACTIVE}; anything else is answered with
 * {@code 403} and an RFC 7807 problem document.
 *
 * <p>Verified service accounts and excluded paths pass. Requests without a JWT also pass, because deciding whether a
 * route needs authentication is the job of the application's Spring Security rules. The filter must run after Spring
 * Security has authenticated the request and has validated the token's signature, expiry, issuer and audience.
 */
public class AwgmentActiveUserFilter extends OncePerRequestFilter {

    private static final String ACTIVE = "ACTIVE";
    private static final String ERROR_TYPE_BASE = "https://awgment.dev/errors/";
    private static final Map<String, String> SECURITY_HEADERS = Map.of(
            "X-Content-Type-Options", "nosniff",
            "X-Frame-Options", "DENY",
            "Cache-Control", "no-cache, no-store, max-age=0, must-revalidate",
            "Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'",
            "Referrer-Policy", "no-referrer",
            "Permissions-Policy", "geolocation=(), microphone=(), camera=()");

    private final ServiceAccountPrincipalDetector serviceAccountDetector;
    private final List<PathPattern> excludedPaths;
    private final UrlPathHelper urlPathHelper = new UrlPathHelper();
    private final ObjectMapper objectMapper =
            JsonMapper.builder().addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class).build();

    /**
     * Creates a filter.
     *
     * @param serviceAccountDetector recognises service accounts, which have no {@code awgment_status}
     * @param excludedPaths          path patterns, relative to the context path, that skip the check, for example
     *                               {@code /actuator/health/**}
     */
    public AwgmentActiveUserFilter(
            ServiceAccountPrincipalDetector serviceAccountDetector, Collection<String> excludedPaths) {
        this.serviceAccountDetector =
                Objects.requireNonNull(serviceAccountDetector, "serviceAccountDetector must not be null");
        this.excludedPaths = Objects.requireNonNull(excludedPaths, "excludedPaths must not be null").stream()
                .map(PathPatternParser.defaultInstance::initFullPathPattern)
                .map(PathPatternParser.defaultInstance::parse)
                .toList();
        // Percent-encoding is left for the pattern matcher, so a path is decoded once, exactly as Spring MVC does it.
        this.urlPathHelper.setUrlDecode(false);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Optional<Jwt> jwt = Optional.ofNullable(authentication).flatMap(AwgmentTokenContext::jwtOf);
        if (jwt.isEmpty() || isAdmitted(jwt.get()) || isExcluded(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        Denial denial = Denial.forStatus(jwt.get().getClaims().get(JwtClaims.AWGMENT_STATUS));
        logger.debug("Request refused: " + denial);
        reject(request, response, denial);
    }

    private boolean isAdmitted(Jwt jwt) {
        return ACTIVE.equals(jwt.getClaims().get(JwtClaims.AWGMENT_STATUS))
                || serviceAccountDetector.isVerifiedServiceAccount(jwt);
    }

    private boolean isExcluded(HttpServletRequest request) {
        PathContainer path;
        try {
            path = PathContainer.parsePath(urlPathHelper.getPathWithinApplication(request));
        } catch (IllegalArgumentException ex) {
            return false; // malformed percent-encoding
        }
        boolean ambiguous = path.elements().stream()
                .filter(PathContainer.PathSegment.class::isInstance)
                .map(segment -> ((PathContainer.PathSegment) segment).valueToMatch())
                .anyMatch(AwgmentActiveUserFilter::isAmbiguous);
        return !ambiguous && excludedPaths.stream().anyMatch(pattern -> pattern.matches(path));
    }

    /**
     * Tells whether another component could read a decoded segment as a different path: dot segments, encoded
     * separators and double encoding. Such a path is never excluded from the check.
     */
    private static boolean isAmbiguous(String segment) {
        return segment.equals(".") || segment.contains("..")
                || segment.chars().anyMatch(c -> c == '/' || c == '\\' || c == '%' || c == ';');
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, Denial denial) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, denial.detail);
        problem.setType(URI.create(ERROR_TYPE_BASE + denial.name().toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setTitle(denial.title);
        problem.setInstance(instanceOf(request));
        problem.setProperty("errorCode", denial.name());
        problem.setProperty("timestamp", Instant.now().toString());

        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        SECURITY_HEADERS.forEach(response::setHeader);
        objectMapper.writeValue(response.getWriter(), problem);
    }

    private static URI instanceOf(HttpServletRequest request) {
        try {
            return URI.create(request.getRequestURI());
        } catch (IllegalArgumentException ex) {
            return URI.create("/");
        }
    }

    /** Reasons for refusing access; the names are the {@code errorCode} values of the account service. */
    private enum Denial {
        ACCESS_PENDING_APPROVAL("Access Pending Approval", "User account is pending administrator approval."),
        ACCESS_REJECTED("Access Rejected", "User account access has been rejected."),
        ACCESS_DISABLED("Access Disabled", "User account is disabled.");

        private final String title;
        private final String detail;

        Denial(String title, String detail) {
            this.title = title;
            this.detail = detail;
        }

        /** Missing and unknown statuses count as not yet approved. */
        static Denial forStatus(Object status) {
            if ("REJECTED".equals(status)) {
                return ACCESS_REJECTED;
            }
            return "DISABLED".equals(status) ? ACCESS_DISABLED : ACCESS_PENDING_APPROVAL;
        }
    }
}
