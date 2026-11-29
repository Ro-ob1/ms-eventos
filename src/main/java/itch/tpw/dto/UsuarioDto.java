package itch.tpw.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Lo que se usa de la respuesta de ms-usuarios (UsuarioResponseDTO de David)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class UsuarioDto {

	private Long id;
	private String nombre;
	private String apellidos;
	private String tipoUsuario;
	private String estado;
}
