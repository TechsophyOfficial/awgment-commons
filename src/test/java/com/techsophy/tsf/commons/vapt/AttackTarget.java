package com.techsophy.tsf.commons.vapt;

import com.techsophy.tsf.commons.acl.AclEvaluator;
import com.techsophy.tsf.commons.client.AccountClientException;
import com.techsophy.tsf.commons.query.Filters;
import com.techsophy.tsf.commons.query.TextQueryBuilder;
import com.techsophy.tsf.commons.security.AwgmentTokenContext;
import com.techsophy.tsf.commons.user.AccountProfileClient;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

/** A service that uses the library as the README describes. The security tests attack it over HTTP. */
@SpringBootApplication
@RestController
class AttackTarget {

    private final AwgmentTokenContext token;
    private final AccountProfileClient profiles;
    private final AclEvaluator acls;

    AttackTarget(AwgmentTokenContext token, AccountProfileClient profiles, AclEvaluator acls) {
        this.token = token;
        this.profiles = profiles;
        this.acls = acls;
    }

    @Bean
    static SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/open/**").permitAll().anyRequest().authenticated())
                .oauth2ResourceServer(server -> server.jwt(Customizer.withDefaults()))
                .build();
    }

    /** Reads the identity before and after a call to the account service, which gives other requests time to run. */
    @GetMapping("/whoami")
    String whoami() {
        String before = identity();
        String profileId = profiles.getCurrentUser().id();
        return Thread.currentThread().isVirtual() + "\n" + before + "\n" + profileId + "\n" + identity();
    }

    @GetMapping({"/open/identity", "/secret"})
    String identity() {
        return token.getTenantId().orElse("-") + " " + token.getUserId().orElse("-") + " "
                + token.getUsername().orElse("-") + " " + token.getTrustedClientRoles();
    }

    @GetMapping("/acl")
    boolean acl(@RequestParam String id, @RequestParam(required = false) String subject) {
        return (subject == null ? acls.evaluateAcl(id, null) : acls.evaluateForSubject(id, subject, null))
                .read().isAllowed();
    }

    @PostMapping("/search")
    String search(@RequestBody Filters filters) {
        filters.validateFields(Set.of("status", "title"));
        return filters.buildAndQuery(new TextQueryBuilder());
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    String badInput(IllegalArgumentException ex) {
        return ex.getMessage();
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    String accountServiceFailed(AccountClientException ex) {
        return ex.getMessage();
    }
}
