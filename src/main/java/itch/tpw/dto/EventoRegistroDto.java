package itch.tpw.dto;

import java.time.LocalDate;
import java.time.LocalTime;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Cuerpo del POST: los campos del evento mas la fecha y el horario, que se envian a ms-agenda
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class EventoRegistroDto {

	private String titulo;
	private String descripcion;
	private Long categoria;
	private Long espacio;
	private Long organizador;
	private Integer cupoMaximo;
	private Boolean esAlAireLibre;
	private LocalDate fecha;
	private LocalTime horaInicio;
	private LocalTime horaFin;
	// Opcional: ultimo dia de un evento de varios dias (mismo espacio y horario cada dia).
	// Si no se envia, o es igual a fecha, el evento es de un solo dia
	private LocalDate fechaFin;
}
