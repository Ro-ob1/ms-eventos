package itch.tpw.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Cuerpo del PATCH /api/v1/eventos/{id}/ubicacion: el id del nuevo espacio (en ms-espacios)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CambioUbicacionDto {

	private Long espacio;
}
