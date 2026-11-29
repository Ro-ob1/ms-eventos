package itch.tpw.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Lo que se usa de una reserva de ms-agenda; estado puede traer LIBERADA
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ReservaDto {

	private Long id;
	private Long eventoId;
	private Long espacioId;
	private String fecha;
	private String horaInicio;
	private String horaFin;
	private String estado;
}
