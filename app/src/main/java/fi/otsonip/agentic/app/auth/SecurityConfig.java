package fi.otsonip.agentic.app.auth;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Login, sessions, CSRF — the parts that are too easy to get wrong by hand.
 *
 * <p>Everything except the login/signup pages and static assets requires authentication. The CSRF
 * token is exposed as a readable {@code XSRF-TOKEN} cookie so htmx can send it back as a header;
 * without that, every htmx POST would return 403.
 *
 * <p>{@code agentic.auth.mode=dev} installs {@link DevAutoLoginFilter}. The pair
 * (dev filter + logout cookie) is what makes "logged out but still able to log in as someone else"
 * work instead of bouncing straight back in.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String[] PUBLIC = {
            "/login", "/signup", "/dev/login", "/app.css", "/htmx.min.js", "/favicon.ico", "/actuator/health"
    };

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public UserDetailsService userDetailsService(UserStore users) {
        return username -> users.byUsername(username)
                .map(u -> org.springframework.security.core.userdetails.User
                        .withUsername(u.username())
                        .password(u.passwordHash())
                        .authorities("ROLE_" + u.role())
                        .disabled(u.disabled())
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException(username));
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, UserStore users,
                                           @Value("${agentic.auth.mode:off}") String mode) throws Exception {
        boolean dev = "dev".equalsIgnoreCase(mode);
        // Deferred CSRF tokens are never written to the cookie unless a page reads them; an htmx
        // client reads only the cookie. Setting the attribute name to null makes the token eager,
        // so XSRF-TOKEN is always present and the raw-value handler above can validate it.
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);
        http
                .authorizeHttpRequests(auth -> auth
                        // An SSE response is completed by an ASYNC dispatch that re-enters this chain
                        // after the body has been written. Authorizing it again denies a request that
                        // already succeeded, and the only thing left to do with a denied, committed
                        // response is the stack trace "Unable to handle the Spring Security Exception
                        // because the response is already committed". The work was authorized when it
                        // started; the re-dispatch is bookkeeping.
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers(PUBLIC).permitAll()
                        .requestMatchers(HttpMethod.POST, "/signup").permitAll()
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login")
                        .successHandler((request, response, authentication) -> {
                            // A real login ends any dev opt-out: the user chose an identity.
                            response.addHeader("Set-Cookie",
                                    DevAutoLoginFilter.OPTOUT_COOKIE + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax");
                            response.sendRedirect("/");
                        })
                        .failureUrl("/login?error")
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .addLogoutHandler((request, response, authentication) -> {
                            if (dev) {
                                response.addHeader("Set-Cookie",
                                        DevAutoLoginFilter.OPTOUT_COOKIE + "=1; Path=/; HttpOnly; SameSite=Lax");
                            }
                        })
                        .logoutSuccessUrl("/login?logout")
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID"))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(SecurityErrors.ENTRY_POINT)
                        .accessDeniedHandler(SecurityErrors.DENIED))
                .csrf(csrf -> csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        // The cookie carries the raw token; the browser reads it and sends it back as
                        // X-XSRF-TOKEN. Spring's default XOR handler expects the *masked* value a page
                        // would render, so the raw header never validates — every POST then redirects
                        // to /login. The plain handler is the documented SPA pairing.
                        .csrfTokenRequestHandler(csrfHandler)
                        // The language switch changes nothing but the caller's own preference, and it
                        // must work on /login, where there is no page-provided token yet.
                        .ignoringRequestMatchers("/lang"));

        if (dev) {
            http.addFilterBefore(new DevAutoLoginFilter(users), UsernamePasswordAuthenticationFilter.class);
        }
        return http.build();
    }
}
