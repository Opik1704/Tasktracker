package com.site.webapp.config;

import com.site.webapp.service.RegistrationService;
import com.site.webapp.service.UserService;
import com.site.webapp.exception.user.UserAlreadyExistsException;
import com.site.webapp.security.GoogleUserDetails;
import org.springframework.dao.DataIntegrityViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

/**
 * Конфигурация безопасности Spring Security.
 * Настраивает:
 * - Формы логина/регистрации
 * - OAuth2 через Google
 * - Права доступа к /admin/**
 * - CSRF для форм с исключением маршрутов /api/**
 * - Методную безопасность (@PreAuthorize)
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class WebSecurityConfig{

    private static final Logger log = LoggerFactory.getLogger(WebSecurityConfig.class);

    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final RegistrationService registrationService;

    public WebSecurityConfig(UserService userService,
                             PasswordEncoder passwordEncoder,
                             RegistrationService registrationService) {
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.registrationService = registrationService;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception{
        http
            .headers(headers -> headers
            .frameOptions(frame -> frame.deny())
            .contentSecurityPolicy(csp -> csp
                    .policyDirectives(
                            "default-src 'self'; " +
                                    "script-src 'self' 'unsafe-inline'; " +
                                    "style-src 'self' 'unsafe-inline' https://stackpath.bootstrapcdn.com; " +
                                    "connect-src 'self' https://stackpath.bootstrapcdn.com; " +
                                    "img-src 'self' data: blob:; " +
                                    "font-src 'self'; " +
                                    "frame-ancestors 'none'; " +
                                    "form-action 'self';"
                    )
            )
            .httpStrictTransportSecurity(hsts -> hsts
                    .includeSubDomains(true)
                    .maxAgeInSeconds(31536000) // 1 год
            )

            .contentTypeOptions(Customizer.withDefaults())

            .referrerPolicy(referrer -> referrer
                    .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)
            )

            .permissionsPolicyHeader(permissions ->
                    permissions.policy("geolocation=(), microphone=(), camera=()")
            )
            )
            .csrf(csrf -> csrf
                    .ignoringRequestMatchers("/api/**")
            )
            .authorizeHttpRequests(auth->auth
                .requestMatchers("/css/**", "/js/**", "/images/**", "/uploads/**", "/favicon.ico").permitAll()
                .requestMatchers("/registration").permitAll()
                .requestMatchers(HttpMethod.GET, "/registration/invite").permitAll()
                .requestMatchers(HttpMethod.POST, "/registration/invite-token").permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/health/liveness", "/actuator/health/readiness")
                    .permitAll()
                .requestMatchers("/authorization").permitAll()
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .anyRequest().authenticated()
            )
             .formLogin(form->form
                     .loginPage("/authorization")
                     .loginProcessingUrl("/authorization")
                     .defaultSuccessUrl("/", true)
                     .failureUrl("/authorization?error=true")
                     .usernameParameter("email")
                     .passwordParameter("password")
                     .permitAll()
             )
            .oauth2Login(oauth2 -> oauth2
                    .loginPage("/authorization")
                    .defaultSuccessUrl("/all-tasks", true)
                    .userInfoEndpoint(userInfo -> userInfo
                        .userService(this::processOAuth2User)
                    )
                )
            .logout(logout -> logout
             .logoutUrl("/logout")
             .logoutSuccessUrl("/authorization?logout=true")
             .permitAll()).authenticationProvider(authenticationProvider());
        return http.build();
    }
    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider(userService);
        authProvider.setPasswordEncoder(passwordEncoder);
        return authProvider;
    }

    /**
     * Обрабатывает OAuth2 пользователя от провайдера (Google).
     * Регистрирует или находит пользователя в системе по данным OAuth2.
     */
    private OAuth2User processOAuth2User(OAuth2UserRequest userRequest) {
        DefaultOAuth2UserService delegate = new DefaultOAuth2UserService();
        OAuth2User oAuth2User = delegate.loadUser(userRequest);

        String provider = userRequest.getClientRegistration().getRegistrationId();

        try {
            return new GoogleUserDetails(registrationService.registerOAuth2User(oAuth2User, provider),
                    oAuth2User.getAttributes());
        } catch (UserAlreadyExistsException | DataIntegrityViolationException e) {
            log.warn("Google OAuth2 отклонён из-за конфликта аккаунтов");
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("account_conflict", "Аккаунт нельзя связать автоматически", null));
        }
    }

}
