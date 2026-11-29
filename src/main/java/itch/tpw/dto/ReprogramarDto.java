package itch.tpw.dto;

import java.time.LocalDate;
import java.time.LocalTime;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Cuerpo del PATCH /api/v1/eventos/{id}/reprogramar: la nueva fecha y horario (viven en ms-agenda)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ReprogramarDto {

	private LocalDate fecha;
	private LocalTime horaInicio;
	private LocalTime horaFin;
}
