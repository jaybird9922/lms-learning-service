package com.learninghub.learning.common;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class ClientConfig {
    /**
     * Builder whose requests to http://<service-name>/… are resolved through Eureka.
     * The observation registry makes every outgoing call a span of the current trace and
     * adds the trace headers (b3) to the request, so the called service joins the same trace.
     */
    @Bean
    @LoadBalanced
    RestClient.Builder loadBalancedRestClientBuilder(ObjectProvider<ObservationRegistry> registry) {
        return RestClient.builder()
                .observationRegistry(registry.getIfAvailable(() -> ObservationRegistry.NOOP));
    }
}
