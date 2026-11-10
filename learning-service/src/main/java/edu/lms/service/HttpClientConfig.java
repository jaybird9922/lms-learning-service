package edu.lms.service;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Service discovery for outbound calls.
 *
 * @LoadBalanced makes "http://user-service" mean "ask Eureka for a live user-service
 * instance and pick one". No host or port of another service is written anywhere.
 * Short timeouts so a slow dependency never hangs a learning-service request.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    @LoadBalanced
    public RestClient.Builder loadBalancedRestClientBuilder() {
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(1000);
        timeouts.setReadTimeout(2000);
        return RestClient.builder().requestFactory(timeouts);
    }
}
