package microbank.gateway_service.filter;

import microbank.common.security.InternalAuthSigner;
import microbank.common.tracing.TraceHeaders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class AuthHeaderPropagationFilter implements GlobalFilter, Ordered {

    private final InternalAuthSigner signer;

    public AuthHeaderPropagationFilter(
            @Value("${microbank.internal-auth.secret:" + InternalAuthSigner.DEV_SECRET + "}") String internalSecret) {
        this.signer = new InternalAuthSigner(internalSecret);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String existingCorr = exchange.getRequest().getHeaders().getFirst(TraceHeaders.CORRELATION_ID);
        String correlationId = (existingCorr == null || existingCorr.isBlank())
                ? UUID.randomUUID().toString()
                : existingCorr.trim();

        exchange.getResponse().getHeaders().set(TraceHeaders.CORRELATION_ID, correlationId);

        return exchange.getPrincipal()
                .cast(Authentication.class)
                .map(auth -> {
                    String roles = auth.getAuthorities().stream()
                            .map(GrantedAuthority::getAuthority)
                            .collect(Collectors.joining(","));
                    String signed = signer.sign(auth.getName(), roles, "gateway-service");
                    ServerHttpRequest mutated = stripSensitiveHeaders(exchange.getRequest().mutate())
                            .header(TraceHeaders.CORRELATION_ID, correlationId)
                            .header(TraceHeaders.AUTHENTICATED_USER, auth.getName())
                            .header(TraceHeaders.AUTHENTICATED_ROLES, roles)
                            .header(TraceHeaders.INTERNAL_AUTH, signed)
                            .header(TraceHeaders.INTERNAL_SERVICE, "gateway-service")
                            .build();
                    return exchange.mutate().request(mutated).build();
                })
                .defaultIfEmpty(exchange.mutate()
                        .request(stripSensitiveHeaders(exchange.getRequest().mutate())
                                .header(TraceHeaders.CORRELATION_ID, correlationId)
                                .build())
                        .build())
                .flatMap(chain::filter);
    }

    private ServerHttpRequest.Builder stripSensitiveHeaders(ServerHttpRequest.Builder builder) {
        return builder.headers(h -> {
            h.remove(TraceHeaders.AUTHENTICATED_USER);
            h.remove(TraceHeaders.AUTHENTICATED_ROLES);
            h.remove(TraceHeaders.INTERNAL_AUTH);
            h.remove(TraceHeaders.INTERNAL_SERVICE);
        });
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }
}
