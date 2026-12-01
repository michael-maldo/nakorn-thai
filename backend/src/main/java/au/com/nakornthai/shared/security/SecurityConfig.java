package au.com.nakornthai.shared.security;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.User;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationFilter jwtFilter) throws Exception {
        return http
                .csrf(csrf -> csrf.ignoringRequestMatchers(request -> "POST".equals(request.getMethod()) && (request.getContextPath()+"/api/payments/paypal/webhook").equals(request.getRequestURI())))
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/menu/homepage", "/api/menu/combos", "/api/menu/collections", "/api/menu/collections/*/items",
                                "/media/menu/*", "/actuator/health", "/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/order-tracking", "/api/integrations/google/callback",
                                "/api/public/google-reviews", "/api/public/testimonials").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/staff/orders/*/tracking/revoke").hasAnyRole("ADMIN", "FOH")
                        .requestMatchers(HttpMethod.GET, "/api/orders/options", "/api/orders/csrf", "/api/orders/*").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/orders", "/api/orders/quote").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/orders/contact-verifications/options").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/orders/contact-verifications", "/api/orders/contact-verifications/*/verify").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/payments/options", "/api/order-verification/options").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/payments/paypal/webhook").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/payments/*", "/api/payments/*/check", "/api/order-verification/start", "/api/order-verification/check").permitAll()
                        .requestMatchers("/api/staff/payments/**").hasAnyRole("ADMIN", "FOH")
                        .requestMatchers(HttpMethod.GET, "/api/functions/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/functions").permitAll()
                        .requestMatchers("/api/staff/functions", "/api/staff/functions/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/reservations/csrf", "/api/reservations/options", "/api/reservations/contact-verifications/options").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/reservations", "/api/reservations/contact-verifications", "/api/reservations/contact-verifications/*/verify").permitAll()
                        .requestMatchers("/api/staff/reservations", "/api/staff/reservations/**").hasAnyRole("ADMIN", "FOH")
                        .requestMatchers(HttpMethod.GET, "/api/identity/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/identity/login", "/api/identity/refresh", "/api/identity/logout").permitAll()
                        .requestMatchers("/api/identity/users", "/api/identity/users/**").hasRole("ADMIN")
                        .requestMatchers("/api/identity/me").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/staff/timekeeping/me", "/api/staff/timekeeping/csrf").hasAnyRole("ADMIN", "FOH", "BOH")
                        .requestMatchers("/api/staff/timekeeping/**").hasRole("ADMIN")
                        .requestMatchers("/api/staff/foh/**").hasAnyRole("ADMIN", "FOH")
                        .requestMatchers("/api/staff/kitchen/**").hasAnyRole("ADMIN", "BOH")
                        .requestMatchers("/api/staff/orders/**").hasAnyRole("ADMIN", "FOH", "BOH")
                        .requestMatchers("/api/staff/menu/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/restaurant/availability").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/staff/restaurant/csrf", "/api/staff/restaurant/ordering").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/staff/restaurant/ordering").hasRole("ADMIN")
                        .requestMatchers("/api/staff/restaurant/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .addFilterBefore(jwtFilter, org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> response.setStatus(401))
                        .accessDeniedHandler((request, response, error) -> response.setStatus(403)))
                // Keep CSRF protection for browser-authenticated staff writes.
                .build();
    }

    @Bean
    UserDetailsService userDetailsService() { return new InMemoryUserDetailsManager(); }
    @Bean
    org.springframework.security.crypto.password.PasswordEncoder passwordEncoder() {
        return new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(12);
    }
    @Bean
    JwtService jwtService(@Value("${JWT_SECRET_BASE64:}") String secret, org.springframework.core.env.Environment environment) {
        return new JwtService(secret, environment.matchesProfiles("prod"));
    }
    @Bean
    JwtAuthenticationFilter jwtAuthenticationFilter(JwtService jwt, au.com.nakornthai.identity.infrastructure.SpringDataStaffSessionRepository sessions) {
        return new JwtAuthenticationFilter(jwt, sessions);
    }
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<JwtAuthenticationFilter> jwtRegistration(JwtAuthenticationFilter filter) {
        var registration=new org.springframework.boot.web.servlet.FilterRegistrationBean<>(filter);
        registration.setEnabled(false);return registration;
    }
}
