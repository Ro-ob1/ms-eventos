package itch.tpw.mapper;

import itch.tpw.dto.EventoDto;
import itch.tpw.dto.EventoRegistroDto;
import itch.tpw.entity.EstadoEvento;
import itch.tpw.entity.Evento;

public class EventoMapper {
	public static EventoDto mapToEventoDto(Evento evento) {
		return new EventoDto(
				evento.getId(),
				evento.getTitulo(),
				evento.getDescripcion(),
				evento.getCategoria(),
				evento.getEspacio(),
				evento.getOrganizador(),
				evento.getCupoMaximo(),
				evento.getEsAlAireLibre(),
				evento.getEstado(),
				null,
				null,
				null,
				null,
				null,
				null,
				null, // fechaFin: tambien se pide a ms-agenda
				null, // aviso: solo si no se pudo avisar a los inscritos
				null // reservaLiberada: tambien se calcula con ms-agenda
				);
	}

	// Un evento nuevo siempre empieza en PROGRAMADO; la fecha y el horario no se guardan aqui
	public static Evento mapToEvento(EventoRegistroDto registroDto) {
		return new Evento(
				null,
				registroDto.getTitulo(),
				registroDto.getDescripcion(),
				registroDto.getCategoria(),
				registroDto.getEspacio(),
				registroDto.getOrganizador(),
				registroDto.getCupoMaximo(),
				registroDto.getEsAlAireLibre(),
				EstadoEvento.PROGRAMADO
				);
	}
}
