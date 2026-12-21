package microbank.gateway_service.filter;

import microbank.common.tracing.TraceHeaders;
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

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String existingCorr = exchange.getRequest().getHeaders().getFirst(TraceHeaders.CORRELATION_ID);
        String correlationId = (existingCorr == null || existingCorr.isBlank())
                ? UUID.randomUUID().toString()
                : existingCorr;

        return exchange.getPrincipal()
                .cast(Authentication.class)
                .map(auth -> {
                    String roles = auth.getAuthorities().stream()
                            .map(GrantedAuthority::getAuthority)
                            .collect(Collectors.joining(","));
                    ServerHttpRequest mutated = exchange.getRequest().mutate()
                            .header(TraceHeaders.CORRELATION_ID, correlationId)
                            .header(TraceHeaders.AUTHENTICATED_USER, auth.getName())
                            .header(TraceHeaders.AUTHENTICATED_ROLES, roles)
                            .build();
                    return exchange.mutate().request(mutated).build();
                })
                .defaultIfEmpty(exchange.mutate()
                        .request(exchange.getRequest().mutate()
                                .header(TraceHeaders.CORRELATION_ID, correlationId)
                                .build())
                        .build())
                .flatMap(chain::filter);
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }
}
