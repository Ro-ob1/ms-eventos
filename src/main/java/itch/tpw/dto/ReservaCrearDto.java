package itch.tpw.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Cuerpo del POST /api/v1/reservas de ms-agenda; fecha y horas van como texto (2026-10-20, 10:00)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ReservaCrearDto {

	private Long eventoId;
	private Long espacioId;
	private String fecha;
	private String horaInicio;
	private String horaFin;
}
