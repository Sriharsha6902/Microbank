package microbank.accountservice.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import microbank.common.security.InternalAuthSigner;
import microbank.common.tracing.TraceHeaders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Component
public class InternalAuthFilter extends OncePerRequestFilter {
    private final InternalAuthSigner signer;
    private final boolean enabled;

    public InternalAuthFilter(
            @Value("${microbank.internal-auth.secret:" + InternalAuthSigner.DEV_SECRET + "}") String secret,
            @Value("${microbank.internal-auth.enabled:true}") boolean enabled) {
        this.signer = new InternalAuthSigner(secret);
        this.enabled = enabled;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (!enabled) {
            chain.doFilter(req, res);
            return;
        }
        String token = req.getHeader(TraceHeaders.INTERNAL_AUTH);
        Optional<InternalAuthSigner.Principal> verified = signer.verify(token);
        if (verified.isPresent()) {
            InternalAuthSigner.Principal p = verified.get();
            List<SimpleGrantedAuthority> authorities = (p.roles() == null || p.roles().isBlank())
                    ? List.of()
                    : Arrays.stream(p.roles().split(","))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .map(SimpleGrantedAuthority::new)
                            .toList();
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(p.username(), null, authorities));
        }
        chain.doFilter(req, res);
    }
}
