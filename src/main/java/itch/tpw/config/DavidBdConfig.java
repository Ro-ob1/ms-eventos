package itch.tpw.config;

// (22 nov 2026) Desactivado: leia directo la base de usuarios de David y el PDF de la maestra lo prohibe (regla 4: un microservicio no accede a la base de otro; la informacion se pide por API). El organizador se valida con UsuarioClient (GET /api/v1/usuarios/{id} de ms-usuarios).
// 
// import org.springframework.beans.factory.annotation.Value;
// import org.springframework.context.annotation.Bean;
// import org.springframework.context.annotation.Configuration;
// import org.springframework.jdbc.core.JdbcTemplate;
// import org.springframework.jdbc.datasource.DriverManagerDataSource;
// 
// // Conexion de solo lectura a la base de usuarios de David (MySQL en Aiven).
// // Es independiente de la base propia de Eventos (PostgreSQL), que sigue siendo la principal de JPA
// @Configuration
// public class DavidBdConfig {
// 
// 	@Bean
// 	public JdbcTemplate davidJdbcTemplate(
// 			@Value("${david.db.url}") String url,
// 			@Value("${david.db.username}") String username,
// 			@Value("${david.db.password:}") String password) {
// 		DriverManagerDataSource dataSource = new DriverManagerDataSource(url, username, password);
// 		dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
// 		return new JdbcTemplate(dataSource);
// 	}
// }
// 
