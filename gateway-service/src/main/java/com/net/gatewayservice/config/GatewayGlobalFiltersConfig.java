package com.net.gatewayservice.config;

import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.DedupeResponseHeaderGatewayFilterFactory;
import org.springframework.cloud.gateway.filter.factory.TokenRelayGatewayFilterFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayGlobalFiltersConfig {

    @Bean
    public GlobalFilter tokenRelayGlobalFilter(TokenRelayGatewayFilterFactory factory) {
        GatewayFilter gatewayFilter = factory.apply();

        return (exchange, chain) ->
                gatewayFilter.filter(exchange, chain);
    }

    @Bean
    public GlobalFilter dedupeCorsResponseHeadersGlobalFilter(DedupeResponseHeaderGatewayFilterFactory factory) {
        GatewayFilter gatewayFilter = factory.apply(config -> {
            config.setName("Access-Control-Allow-Credentials Access-Control-Allow-Origin");
            config.setStrategy(DedupeResponseHeaderGatewayFilterFactory.Strategy.RETAIN_FIRST);
        });

        return (exchange, chain) ->
                gatewayFilter.filter(exchange, chain);
    }
}
