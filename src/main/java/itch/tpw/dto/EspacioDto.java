package itch.tpw.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Lo que se usa de la respuesta de ms-espacios (tipo y estado llegan como texto)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class EspacioDto {

	private Long id;
	private String nombre;
	private Integer capacidad;
	private Boolean esAlAireLibre;
	private String estado;
	private Integer estatus;
}
