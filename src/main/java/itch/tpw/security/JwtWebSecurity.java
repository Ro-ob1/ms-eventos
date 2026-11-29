package itch.tpw.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// Seguridad de ms-eventos: cada peticion debe traer "Authorization: Bearer <token>".
// El token lo crea ms-autenticacion (David); aqui solo se comprueba su firma y su vigencia.
@Configuration
@EnableWebSecurity
public class JwtWebSecurity {

	// Misma llave que usa ms-autenticacion para firmar (HS256)
	@Value("${jwt.secret}")
	private String secret;

	@Bean
	JwtDecoder jwtDecoder() {
		SecretKey llave = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
		return NimbusJwtDecoder.withSecretKey(llave).macAlgorithm(MacAlgorithm.HS256).build();
	}

	// El rol viene en el claim "rol" (por ejemplo ORGANIZADOR); Spring Security lo usa como ROLE_ORGANIZADOR
	@Bean
	JwtAuthenticationConverter jwtAuthenticationConverter() {
		JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
		roles.setAuthoritiesClaimName("rol");
		roles.setAuthorityPrefix("ROLE_");
		JwtAuthenticationConverter convertidor = new JwtAuthenticationConverter();
		convertidor.setJwtGrantedAuthoritiesConverter(roles);
		return convertidor;
	}

	@Bean
	SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
		http
			// API sin sesion ni cookies: no hace falta CSRF y cada peticion lleva su token
			.csrf(csrf -> csrf.disable())
			.sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			// Deja pasar el CORS que ya declaran los controllers con @CrossOrigin
			.cors(Customizer.withDefaults())
			.authorizeHttpRequests(auth -> auth

				// ── Publico ───────────────────────────────────────────────────
				.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
				.requestMatchers("/actuator/health").permitAll()
				// Pagina interna de errores de Spring: si queda protegida, cualquier error (por ejemplo una busqueda
				// con ";" o "%" que Spring rechaza) se convierte en 401 "falta el token" y el frontend cierra la sesion
				.requestMatchers("/error").permitAll()

				// ── Consultar y buscar eventos: cualquier usuario con token valido
				// (23 nov 2026) Pagina de inicio (pedido de la maestra): la lista y la consulta por id se ven sin iniciar sesion,
				// pero solo los presentes y futuros (ver EventoController). Las busquedas siguen pidiendo token
				.requestMatchers(HttpMethod.GET, "/api/v1/eventos", "/api/v1/eventos/*").permitAll()
				.requestMatchers(HttpMethod.GET, "/api/v1/eventos/**").authenticated()

				// ── Registrar, editar y cambiar el estado (cancelar): ORGANIZADOR o ADMINISTRADOR
				.requestMatchers("/api/v1/eventos/**").hasAnyRole("ORGANIZADOR", "ADMINISTRADOR")

				.anyRequest().authenticated())
			.oauth2ResourceServer(oauth -> oauth
				.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
				// Sin token, vencido o con firma invalida: 401 en el formato de error del contrato
				.authenticationEntryPoint((request, response, ex) -> escribirError(request, response,
						HttpStatus.UNAUTHORIZED, "NO_AUTENTICADO",
						"Falta el token, expiro o es invalido"))
				// Token valido pero con un rol sin acceso: 403
				.accessDeniedHandler((request, response, ex) -> escribirError(request, response,
						HttpStatus.FORBIDDEN, "SIN_PERMISO",
						"Tu rol no tiene permiso para esta operacion")));
		return http.build();
	}

	// Estos errores ocurren antes de llegar al controller, asi que se escriben aqui con el mismo formato
	// que GlobalExceptionHandler: { timestamp, status, error, message, path, detalles }
	private void escribirError(HttpServletRequest request, HttpServletResponse response,
			HttpStatus status, String codigo, String mensaje) throws IOException {
		String timestamp = LocalDateTime.now(ZoneId.of("America/Mexico_City"))
				.truncatedTo(ChronoUnit.SECONDS).toString();
		String cuerpo = "{\"timestamp\":\"" + timestamp + "\",\"status\":" + status.value()
				+ ",\"error\":\"" + codigo + "\",\"message\":\"" + mensaje
				+ "\",\"path\":\"" + request.getRequestURI().replace("\\", "").replace("\"", "")
				+ "\",\"detalles\":[]}";
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		response.getWriter().write(cuerpo);
	}
}
