package itch.tpw.dto;

import itch.tpw.entity.EstadoEvento;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Cuerpo del PATCH /api/v1/eventos/{id}/estado
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CambioEstadoDto {

	private EstadoEvento estado;
}
