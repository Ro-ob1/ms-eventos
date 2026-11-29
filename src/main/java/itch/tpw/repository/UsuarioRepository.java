package itch.tpw.repository;

// (22 nov 2026) Desactivado: leia directo la base de usuarios de David y el PDF de la maestra lo prohibe (regla 4: un microservicio no accede a la base de otro; la informacion se pide por API). El organizador se valida con UsuarioClient (GET /api/v1/usuarios/{id} de ms-usuarios).
// 
// import java.util.List;
// import java.util.Optional;
// 
// import org.springframework.beans.factory.annotation.Qualifier;
// import org.springframework.beans.factory.annotation.Value;
// import org.springframework.jdbc.core.JdbcTemplate;
// import org.springframework.stereotype.Repository;
// 
// import itch.tpw.dto.UsuarioDto;
// 
// // Lee un usuario directamente de la base de David (db_usuarios, solo lectura) y lo devuelve
// // como el mismo UsuarioDto que antes llegaba por Feign desde ms-usuarios
// @Repository
// public class UsuarioRepository {
// 
// 	private final JdbcTemplate jdbcTemplate;
// 	private final String consulta;
// 
// 	public UsuarioRepository(@Qualifier("davidJdbcTemplate") JdbcTemplate jdbcTemplate,
// 			@Value("${david.db.consulta-usuario}") String consulta) {
// 		this.jdbcTemplate = jdbcTemplate;
// 		this.consulta = consulta;
// 	}
// 
// 	public Optional<UsuarioDto> findById(Long id) {
// 		List<UsuarioDto> usuarios = jdbcTemplate.query(consulta,
// 				(rs, fila) -> new UsuarioDto(
// 						rs.getLong("id"),
// 						rs.getString("nombre"),
// 						rs.getString("apellidos"),
// 						rs.getString("tipoUsuario"),
// 						rs.getString("estado")),
// 				id);
// 		return usuarios.stream().findFirst();
// 	}
// }
// 
