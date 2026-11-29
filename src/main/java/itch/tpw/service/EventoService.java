package itch.tpw.service;

import java.util.List;

import itch.tpw.dto.CambioEstadoDto;
import itch.tpw.dto.CambioUbicacionDto;
import itch.tpw.dto.EventoDto;
import itch.tpw.dto.EventoRegistroDto;
import itch.tpw.dto.ReprogramarDto;
import itch.tpw.entity.EstadoEvento;

public interface EventoService {
	// usuarioId y rol salen del token
	EventoDto createEvento(EventoRegistroDto registroDto, Long usuarioId, String rol);

	// EventoDto getEventoById(Long id);
	// rol (del token): ESTUDIANTE e INVITADO solo consultan eventos presentes y futuros
	EventoDto getEventoById(Long id, String rol);

	// Los filtros son opcionales (null = sin filtrar)
	// List<EventoDto> getAllEventos(EstadoEvento estado, Long categoria, Long espacio, Long organizador);
	// fecha: AAAA-MM-DD, los eventos de ese dia
	List<EventoDto> getAllEventos(EstadoEvento estado, Long categoria, Long espacio, Long organizador, String fecha,
			String rol);

	// List<EventoDto> buscarEventosPorTitulo(String titulo);
	List<EventoDto> buscarEventosPorTitulo(String titulo, String rol);

	// List<EventoDto> buscarEventosPorLugar(String lugar);
	List<EventoDto> buscarEventosPorLugar(String lugar, String rol);

	EventoDto updateEvento(Long id, EventoDto updateEvento, Long usuarioId, String rol);

	EventoDto cambiarEstado(Long id, CambioEstadoDto cambioEstadoDto, Long usuarioId, String rol);

	// Nueva fecha y horario: el evento queda REPROGRAMADO
	EventoDto reprogramar(Long id, ReprogramarDto reprogramarDto, Long usuarioId, String rol);

	// Otro espacio: el evento queda CAMBIO_UBICACION
	EventoDto cambiarUbicacion(Long id, CambioUbicacionDto cambioUbicacionDto, Long usuarioId, String rol);
}
