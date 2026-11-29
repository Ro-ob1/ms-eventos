package itch.tpw.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Lo que se usa de la respuesta de ms-categorias
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CategoriaDto {

	private Long id;
	private String nombre;
	private Integer estatus;
}
