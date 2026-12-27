package com.krikbuzz.live;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.cors.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class Auth {
    record User(String id,String email,String name,String role) {}
    record Account(User user,String hash) {}
    private final JdbcTemplate db;
    private final Json json;
    private final byte[] secret;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    Auth(JdbcTemplate db,Json json,@Value("${app.jwt-secret}") String configured) {
        this.db=db; this.json=json;
        if(configured.isBlank()) {
            secret=new byte[32]; new SecureRandom().nextBytes(secret);
        } else {
            secret=configured.getBytes(StandardCharsets.UTF_8);
            if(secret.length<32) throw new IllegalArgumentException("JWT_SECRET must be at least 32 bytes");
        }
    }
    private Optional<Account> account(String sql,String value) {
        return db.query(sql,(rs,i)->new Account(new User(rs.getString("id"),rs.getString("email"),rs.getString("name"),rs.getString("role")),rs.getString("password_hash")),value).stream().findFirst();
    }
    Optional<Account> byEmail(String email) { return account("SELECT * FROM users WHERE email=?",email.trim().toLowerCase(Locale.ROOT)); }
    Optional<Account> byId(String id) { return account("SELECT * FROM users WHERE id=?",id); }
    private User create(String email,String password,String name,String role) {
        if(password.getBytes(StandardCharsets.UTF_8).length>72) throw ApiError.bad("Password must be at most 72 UTF-8 bytes");
        User user=new User(UUID.randomUUID().toString(),email.trim().toLowerCase(Locale.ROOT),name.trim(),role);
        try { db.update("INSERT INTO users(id,email,name,password_hash,role,created_at) VALUES(?,?,?,?,?,?)",user.id,user.email,user.name,encoder.encode(password),role,System.currentTimeMillis()); }
        catch(DuplicateKeyException e) { throw ApiError.conflict("Email is already registered"); }
        return user;
    }
    User signup(String email,String password,String name) { return create(email,password,name,"FAN"); }
    User login(String email,String password) {
        Account a=byEmail(email).orElse(null);
        if(a==null || !encoder.matches(password,a.hash)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid email or password");
        return a.user;
    }
    void seedAdmin(String email,String password) {
        if(email.isBlank() && password.isBlank()) return;
        if(email.isBlank() || password.length()<12) throw new IllegalArgumentException("Admin email and password (at least 12 chars) required together");
        if(byEmail(email).isEmpty()) {
            try { create(email,password,"Match Admin","ADMIN"); }
            catch(ResponseStatusException e) {
                if(byEmail(email).filter(a->a.user.role.equals("ADMIN")).isEmpty()) throw e;
            }
        } else if(!byEmail(email).orElseThrow().user.role.equals("ADMIN")) {
            throw new IllegalStateException("Configured admin email is already a fan; refusing escalation");
        }
    }
    private byte[] sign(String data) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret,"HmacSHA256")); return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }
    String token(User u) {
        try {
            String header=B64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
            String payload=B64.encodeToString(json.write(Map.of("sub",u.id,"exp",Instant.now().getEpochSecond()+86400,"iss","krikbuzz-live")).getBytes(StandardCharsets.UTF_8));
            String data=header+"."+payload;
            return data+"."+B64.encodeToString(sign(data));
        } catch(Exception e) { throw new IllegalStateException(e); }
    }
    Optional<User> verify(String token) {
        try {
            if(token.length()>4096) return Optional.empty();
            String[] p=token.split("\\.",-1); if(p.length!=3) return Optional.empty();
            if(!MessageDigest.isEqual(sign(p[0]+"."+p[1]),Base64.getUrlDecoder().decode(p[2]))) return Optional.empty();
            Map<String,Object> claims=json.map(new String(Base64.getUrlDecoder().decode(p[1]),StandardCharsets.UTF_8));
            if(!"krikbuzz-live".equals(claims.get("iss")) || ((Number)claims.get("exp")).longValue()<=Instant.now().getEpochSecond()) return Optional.empty();
            return byId((String)claims.get("sub")).map(Account::user);
        } catch(Exception e) { return Optional.empty(); }
    }
    Map<String,Object> response(User u) { return Map.of("token",token(u),"user",u); }
}
@RestController
@RequestMapping("/api/auth")
class AuthController {
    record Signup(@NotBlank @Email @Size(max=254) String email,@NotBlank @Size(min=8,max=72) String password,@NotBlank @Size(max=80) String name) {}
    record Login(@NotBlank @Email @Size(max=254) String email,@NotBlank @Size(max=72) String password) {}
    private final Auth auth;
    AuthController(Auth auth) { this.auth=auth; }
    @PostMapping("/signup") @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> signup(@Valid @RequestBody Signup body) { return auth.response(auth.signup(body.email,body.password,body.name)); }
    @PostMapping("/login")
    Map<String,Object> login(@Valid @RequestBody Login body) { return auth.response(auth.login(body.email,body.password)); }
}
@Configuration
@EnableWebSecurity
class SecurityConfig {
    @Bean ApplicationRunner adminSeed(Auth auth,@Value("${app.admin-email}") String email,@Value("${app.admin-password}") String password) {
        return args->auth.seedAdmin(email,password);
    }
    @Bean SecurityFilterChain security(HttpSecurity http,Auth auth) throws Exception {
        return http.csrf(c->c.disable()).cors(c->{}).sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
          .authorizeHttpRequests(a->a.requestMatchers("/api/health","/api/auth/**","/ws").permitAll()
            .requestMatchers(org.springframework.http.HttpMethod.GET,"/api/matches","/api/matches/**").permitAll()
            .requestMatchers(org.springframework.http.HttpMethod.POST,"/api/matches/*/simulate").hasRole("ADMIN")
            .requestMatchers("/api/**").authenticated().anyRequest().permitAll())
          .exceptionHandling(e->e.authenticationEntryPoint((req,res,ex)->{res.setStatus(401);res.setContentType("application/json");res.getWriter().write("{\"error\":\"Authentication required\"}");})
            .accessDeniedHandler((req,res,ex)->{res.setStatus(403);res.setContentType("application/json");res.getWriter().write("{\"error\":\"Forbidden\"}");}))
          .addFilterBefore(new OncePerRequestFilter() {
              @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws ServletException,java.io.IOException {
                  String h=req.getHeader("Authorization");
                  if(h!=null && h.startsWith("Bearer ")) auth.verify(h.substring(7)).ifPresent(u->SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(u,null,List.of(new SimpleGrantedAuthority("ROLE_"+u.role())))));
                  chain.doFilter(req,res);
              }
          },UsernamePasswordAuthenticationFilter.class).build();
    }
    @Bean CorsConfigurationSource cors(@Value("${app.allowed-origins}") String origins) {
        CorsConfiguration config=new CorsConfiguration(); config.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).toList());
        config.setAllowedMethods(List.of("GET","POST","OPTIONS"));config.setAllowedHeaders(List.of("Authorization","Content-Type"));config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source=new UrlBasedCorsConfigurationSource();source.registerCorsConfiguration("/**",config);return source;
    }
}
