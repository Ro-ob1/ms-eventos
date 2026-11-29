package itch.tpw.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Cuerpo del POST /api/v1/reservas/varios-dias de ms-agenda (contrato v3 de David):
// el mismo espacio y horario cada dia, de fechaInicio a fechaFin (ambos incluidos); fechas y horas como texto
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ReservaVariosDiasDto {

	private Long eventoId;
	private Long espacioId;
	private String fechaInicio;
	private String fechaFin;
	private String horaInicio;
	private String horaFin;
}
