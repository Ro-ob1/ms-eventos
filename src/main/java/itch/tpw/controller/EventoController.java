package itch.tpw.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import itch.tpw.dto.CambioEstadoDto;
import itch.tpw.dto.CambioUbicacionDto;
import itch.tpw.dto.EventoDto;
import itch.tpw.dto.EventoRegistroDto;
import itch.tpw.dto.ReprogramarDto;
import itch.tpw.entity.EstadoEvento;
import itch.tpw.service.EventoService;
import lombok.AllArgsConstructor;

@RestController
// @CrossOrigin("*") (29 nov 2026) El CORS se configura en config/CorsConfig con la variable CORS_ORIGENES
@AllArgsConstructor
@RequestMapping("/api/v1/eventos")
public class EventoController {
	private EventoService eventoService;

	@PostMapping
	public ResponseEntity<EventoDto> createEvento(@RequestBody EventoRegistroDto registroDto,
			@AuthenticationPrincipal Jwt jwt) {
		EventoDto saved = eventoService.createEvento(registroDto, usuarioIdDe(jwt), jwt.getClaimAsString("rol"));
		return new ResponseEntity<>(saved, HttpStatus.CREATED);
	}

	// (23 nov 2026) Sin sesion (pagina de inicio) se consulta como INVITADO: solo eventos presentes y futuros
	private String rolDe(Jwt jwt) {
		return jwt == null ? "INVITADO" : jwt.getClaimAsString("rol");
	}

	// Sin sesion no se muestra quien organiza (dato de una persona)
	private EventoDto paraPublico(EventoDto evento, Jwt jwt) {
		if (jwt == null) {
			evento.setOrganizador(null);
			evento.setOrganizadorNombre(null);
		}
		return evento;
	}

	// Id del usuario que hace la peticion (claim usuarioId del token)
	private Long usuarioIdDe(Jwt jwt) {
		if (!(jwt.getClaim("usuarioId") instanceof Number usuarioId)) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "El token no trae el usuarioId");
		}
		return usuarioId.longValue();
	}

	// (23 nov 2026) Las consultas reciben el rol del token: ESTUDIANTE e INVITADO solo ven eventos presentes y futuros
	// @GetMapping("{id}")
	// public ResponseEntity<EventoDto> getEventoById(@PathVariable("id") Long id) {
	// 	return ResponseEntity.ok(eventoService.getEventoById(id));
	// }
	@GetMapping("{id}")
	public ResponseEntity<EventoDto> getEventoById(@PathVariable("id") Long id, @AuthenticationPrincipal Jwt jwt) {
		// return ResponseEntity.ok(eventoService.getEventoById(id, jwt.getClaimAsString("rol")));
		return ResponseEntity.ok(paraPublico(eventoService.getEventoById(id, rolDe(jwt)), jwt));
	}

	// Filtros opcionales: ?estado=&categoria=&espacio=&organizador=
	// @GetMapping
	// public ResponseEntity<List<EventoDto>> getAllEventos(
	// 		@RequestParam(name = "estado", required = false) EstadoEvento estado,
	// 		@RequestParam(name = "categoria", required = false) Long categoria,
	// 		@RequestParam(name = "espacio", required = false) Long espacio,
	// 		@RequestParam(name = "organizador", required = false) Long organizador) {
	// 	return ResponseEntity.ok(eventoService.getAllEventos(estado, categoria, espacio, organizador));
	// }
	// Filtros opcionales: ?estado=&categoria=&espacio=&organizador=&fecha=AAAA-MM-DD
	@GetMapping
	public ResponseEntity<List<EventoDto>> getAllEventos(
			@RequestParam(name = "estado", required = false) EstadoEvento estado,
			@RequestParam(name = "categoria", required = false) Long categoria,
			@RequestParam(name = "espacio", required = false) Long espacio,
			@RequestParam(name = "organizador", required = false) Long organizador,
			@RequestParam(name = "fecha", required = false) String fecha,
			@AuthenticationPrincipal Jwt jwt) {
		// return ResponseEntity.ok(eventoService.getAllEventos(estado, categoria, espacio, organizador, fecha,
		// 		jwt.getClaimAsString("rol")));
		// Sin sesion tampoco se filtra por organizador
		List<EventoDto> eventos = eventoService.getAllEventos(estado, categoria, espacio, jwt == null ? null : organizador,
				fecha, rolDe(jwt));
		eventos.forEach(e -> paraPublico(e, jwt));
		return ResponseEntity.ok(eventos);
	}

	// Busqueda por nombre: los eventos cuyo titulo contiene el texto
	// @GetMapping("buscar/{nombre}")
	// public ResponseEntity<List<EventoDto>> buscarEventosPorTitulo(@PathVariable("nombre") String nombre) {
	// 	return ResponseEntity.ok(eventoService.buscarEventosPorTitulo(nombre));
	// }
	@GetMapping("buscar/{nombre}")
	public ResponseEntity<List<EventoDto>> buscarEventosPorTitulo(@PathVariable("nombre") String nombre,
			@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(eventoService.buscarEventosPorTitulo(nombre, jwt.getClaimAsString("rol")));
	}

	// Busqueda por lugar: los eventos de los espacios cuyo nombre contiene el texto (consulta a ms-espacios)
	// @GetMapping("lugar/{nombre}")
	// public ResponseEntity<List<EventoDto>> buscarEventosPorLugar(@PathVariable("nombre") String nombre) {
	// 	return ResponseEntity.ok(eventoService.buscarEventosPorLugar(nombre));
	// }
	@GetMapping("lugar/{nombre}")
	public ResponseEntity<List<EventoDto>> buscarEventosPorLugar(@PathVariable("nombre") String nombre,
			@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(eventoService.buscarEventosPorLugar(nombre, jwt.getClaimAsString("rol")));
	}

	@PutMapping("{id}")
	public ResponseEntity<EventoDto> updateEvento(
			@PathVariable("id") Long id,
			@RequestBody EventoDto updateEvento,
			@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(eventoService.updateEvento(id, updateEvento, usuarioIdDe(jwt), jwt.getClaimAsString("rol")));
	}

	@PatchMapping("{id}/estado")
	public ResponseEntity<EventoDto> cambiarEstado(
			@PathVariable("id") Long id,
			@RequestBody CambioEstadoDto cambioEstadoDto,
			@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(eventoService.cambiarEstado(id, cambioEstadoDto, usuarioIdDe(jwt), jwt.getClaimAsString("rol")));
	}

	@PatchMapping("{id}/reprogramar")
	public ResponseEntity<EventoDto> reprogramar(
			@PathVariable("id") Long id,
			@RequestBody ReprogramarDto reprogramarDto,
			@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(eventoService.reprogramar(id, reprogramarDto, usuarioIdDe(jwt), jwt.getClaimAsString("rol")));
	}

	@PatchMapping("{id}/ubicacion")
	public ResponseEntity<EventoDto> cambiarUbicacion(
			@PathVariable("id") Long id,
			@RequestBody CambioUbicacionDto cambioUbicacionDto,
			@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(eventoService.cambiarUbicacion(id, cambioUbicacionDto, usuarioIdDe(jwt), jwt.getClaimAsString("rol")));
	}
}
