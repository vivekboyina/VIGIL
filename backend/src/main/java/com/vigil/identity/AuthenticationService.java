package com.vigil.identity;

import com.vigil.api.error.ConflictException;
import com.vigil.identity.api.LoginResponse;
import com.vigil.identity.api.UserResponse;
import com.vigil.identity.security.CurrentUser;
import com.vigil.identity.security.JwtTokens;
import java.util.UUID;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthenticationService {
    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final JwtTokens tokens;
    private final String dummyHash;

    public AuthenticationService(AppUserRepository users, PasswordEncoder passwords, JwtTokens tokens) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    public UserResponse register(String email, String password) {
        UUID id = UUID.randomUUID();
        if (users.insertIfEmailAvailable(id, email, passwords.encode(password)) == 0) {
            throw new ConflictException();
        }
        return new UserResponse(id, email);
    }

    public LoginResponse login(String email, String password) {
        AppUser user = users.findByEmail(email).orElse(null);
        String hash = user == null ? dummyHash : user.getPasswordHash();
        if (!passwords.matches(password, hash) || user == null) {
            throw new BadCredentialsException("Authentication failed.");
        }
        return new LoginResponse(tokens.issue(user.getId()), "Bearer", tokens.lifetimeSeconds());
    }

    public UserResponse profile(CurrentUser user) {
        return users.findById(user.id()).map(UserResponse::from)
                .orElseThrow(() -> new BadCredentialsException("Authentication failed."));
    }
}
