package org.start1spark.inventory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

// Sets up the two demo logins and controls which pages each role can open.
@Configuration
class SecurityConfig{
    
    @Bean
    InMemoryUserDetailsManager demoUser(
        @Value("${SPARK_ADMIN_PASSWORD}") String admin,
        @Value("${SPARK_VOLUNTEER_PASSWORD}") String volunteer){
            if(admin.isBlank() || volunteer.isBlank() || admin.equals(volunteer)){
                throw new IllegalArgumentException("Set two distinct, nonempty demo passwords.");
            }

            var encoder = new BCryptPasswordEncoder();
            return new InMemoryUserDetailsManager(
                User.withUsername("admin")
                    .password("{bcrypt}" + encoder.encode(admin))
                    .roles("ADMIN")
                    .build(),
                User.withUsername("volunteer")
                    .password("{bcrypt}" + encoder.encode(volunteer))
                    .roles("VOLUNTEER")
                    .build()
            );

        }

        @Bean
        SecurityFilterChain access(HttpSecurity http) throws Exception{
            return http.authorizeHttpRequests(rules -> rules
                .requestMatchers("/style.css", "/start1spark.png", "/forms.js", "/error")
                    .permitAll()
                .requestMatchers("/setup", "/setup/**", "/reports", "/legacy")
                    .hasRole("ADMIN")
                .anyRequest()
                    .authenticated())
                .formLogin(Customizer.withDefaults())
                .build();
        }
    
}