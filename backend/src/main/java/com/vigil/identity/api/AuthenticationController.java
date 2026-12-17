package com.vigil.identity.api;

import com.vigil.identity.AuthRateLimiter;
import com.vigil.identity.AuthenticationService;
import com.vigil.identity.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AuthenticationController {
    private final AuthenticationService identity;
    private final AuthRateLimiter attempts;

    public AuthenticationController(AuthenticationService identity, AuthRateLimiter attempts) {
        this.identity = identity;
        this.attempts = attempts;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@Valid @RequestBody RegisterRequest input, HttpServletRequest request) {
        attempts.acquire(request.getRemoteAddr(), input.email());
        return identity.register(input.email(), input.password());
    }

    @PostMapping("/auth/login")
    ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest input, HttpServletRequest request) {
        attempts.acquire(request.getRemoteAddr(), input.email());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(identity.login(input.email(), input.password()));
    }

    @GetMapping("/me")
    UserResponse profile(@AuthenticationPrincipal Jwt principal) {
        return identity.profile(CurrentUser.from(principal));
    }
}
