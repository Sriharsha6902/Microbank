package microbank.gateway_service.security.jwt;

import lombok.RequiredArgsConstructor;
import microbank.gateway_service.security.jwt.util.JwtUtil;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.List;

@RequiredArgsConstructor
@Component
public class JwtAuthManager implements ReactiveAuthenticationManager {

    private final JwtUtil jwtUtil;

    @Override
    public Mono<Authentication> authenticate(Authentication authentication) {
        if (authentication == null || authentication.getCredentials() == null) {
            return Mono.error(new BadCredentialsException("Missing JWT token"));
        }
        String token = authentication.getCredentials().toString();
        if (!jwtUtil.isAccessTokenValid(token)) {
            return Mono.error(new BadCredentialsException("Invalid or expired JWT access token"));
        }
        String username = jwtUtil.extractUsername(token);
        String rolesHeader = jwtUtil.extractRoles(token);
        List<SimpleGrantedAuthority> authorities = (rolesHeader == null || rolesHeader.isBlank())
                ? List.of(new SimpleGrantedAuthority("ROLE_USER"))
                : Arrays.stream(rolesHeader.split(","))
                        .map(String::trim)
                        .filter(r -> !r.isEmpty())
                        .map(SimpleGrantedAuthority::new)
                        .toList();
        return Mono.just(new UsernamePasswordAuthenticationToken(username, token, authorities));
    }

    public ServerAuthenticationConverter authenticationConverter() {
        return exchange -> {
            String header = exchange.getRequest().getHeaders().getFirst("Authorization");
            if (header != null && header.startsWith("Bearer ")) {
                String token = header.substring(7);
                return Mono.just(new UsernamePasswordAuthenticationToken(null, token));
            }
            return Mono.empty();
        };
    }
}
