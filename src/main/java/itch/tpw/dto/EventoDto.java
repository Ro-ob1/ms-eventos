package itch.tpw.dto;

import itch.tpw.entity.EstadoEvento;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Evento tal como se guarda: la fecha y el horario viven en ms-agenda
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class EventoDto {

	private Long id;
	private String titulo;
	private String descripcion;
	private Long categoria;
	private Long espacio;
	private Long organizador;
	private Integer cupoMaximo;
	private Boolean esAlAireLibre;
	private EstadoEvento estado;
	// Se llenan con los datos de otros servicios; quedan en null si ese servicio no responde
	private String categoriaNombre;
	private String espacioNombre;
	private String organizadorNombre;
	// La fecha y el horario no se guardan aqui: se piden a ms-agenda
	private String fecha;
	private String horaInicio;
	private String horaFin;
	// Ultimo dia del evento (igual a fecha si es de un solo dia); tambien viene de ms-agenda
	private String fechaFin;
	// Solo en las respuestas de cancelar, reprogramar o cambiar de lugar: si no se pudo avisar a los inscritos
	// (Inscripciones o Notificaciones no respondieron) lo dice aqui; null si se aviso a todos
	private String aviso;
	// true si el evento sigue vigente pero su reserva se libero fuera de Eventos (por ejemplo, desde Reservas
	// de la agenda): no tiene fecha y se puede reprogramar (aparta una nueva) o cancelar
	private Boolean reservaLiberada;
}
