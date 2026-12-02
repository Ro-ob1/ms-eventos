package itch.tpw.service.impl;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.server.ResponseStatusException;

import feign.FeignException;
import itch.tpw.client.AgendaClient;
import itch.tpw.client.CategoriaClient;
import itch.tpw.client.EspacioClient;
import itch.tpw.client.InscripcionClient;
import itch.tpw.client.NotificacionClient;
import itch.tpw.client.UsuarioClient;
import itch.tpw.config.EventosConfig;
import itch.tpw.dto.CambioEstadoDto;
import itch.tpw.dto.CambioUbicacionDto;
import itch.tpw.dto.CategoriaDto;
import itch.tpw.dto.EspacioDto;
import itch.tpw.dto.EventoDto;
import itch.tpw.dto.EventoRegistroDto;
import itch.tpw.dto.NotificacionDto;
import itch.tpw.dto.ReprogramarDto;
import itch.tpw.dto.ReservaCrearDto;
import itch.tpw.dto.ReservaDto;
import itch.tpw.dto.ReservaVariosDiasDto;
import itch.tpw.dto.UsuarioDto;
import itch.tpw.entity.EstadoEvento;
import itch.tpw.entity.Evento;
import itch.tpw.mapper.EventoMapper;
import itch.tpw.repository.EventoRepository;
// import itch.tpw.repository.UsuarioRepository; (desactivado: leia la base de David)
import itch.tpw.service.EventoService;
import lombok.AllArgsConstructor;

@Service
@AllArgsConstructor
public class EventoServiceImpl implements EventoService {

	private static final DateTimeFormatter FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm");
	private static final Pattern CAMPO_MESSAGE = Pattern.compile("\"message\"\\s*:\\s*\"([^\"]*)\"");
	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");
	// (2 dic 2026) Hilos para pedir a los otros servicios al mismo tiempo: antes se pedia uno por uno
	// (los nombres y una reserva por evento) y la lista de 11 eventos tardaba ~7.5 s en la nube
	private static final ExecutorService CONSULTAS = Executors.newFixedThreadPool(16, tarea -> {
		Thread hilo = new Thread(tarea, "consultas-eventos");
		hilo.setDaemon(true);
		return hilo;
	});
	// (2 dic 2026) Los nombres de categorias y espacios casi no cambian: se recuerdan 5 minutos para no pedirlos
	// en cada lista (ms-categorias tarda ~1 s por consulta). Si se renombra uno, la lista lo muestra en <= 5 min
	private static final long VIGENCIA_NOMBRES_MS = 5 * 60 * 1000;
	private static final Map<Long, NombreRecordado> CATEGORIAS_RECORDADAS = new ConcurrentHashMap<>();
	private static final Map<Long, NombreRecordado> ESPACIOS_RECORDADOS = new ConcurrentHashMap<>();

	private record NombreRecordado(String nombre, long hasta) {
	}
	// (2 dic 2026) Si la agenda no responde, durante 1 minuto la lista ya no la espera (los eventos salen sin fecha);
	// antes cada carga de la lista esperaba los 10 s del read-timeout
	private static final long PAUSA_AGENDA_CAIDA_MS = 60 * 1000;
	private static volatile long agendaCaidaHasta = 0;
	// Un evento de varios dias dura como maximo 31 dias (misma regla que ms-agenda)
	private static final int DIAS_MAXIMOS = 31;
	// Horario institucional de los eventos (22 nov 2026): de 07:00 a 21:00, el mismo rango que dibuja la Agenda de David.
	// Es regla de Eventos (no de ms-agenda): un evento fuera de ese rango no se veria en la Agenda del front
	private static final LocalTime HORA_APERTURA = LocalTime.of(7, 0);
	private static final LocalTime HORA_CIERRE = LocalTime.of(21, 0);
	// Limites de texto (la columna de la base admite 255)
	private static final int TITULO_MINIMO = 3;
	private static final int TITULO_MAXIMO = 100;
	private static final int DESCRIPCION_MAXIMA = 255;
	// Letras (con acentos y enie), numeros, espacios y signos de puntuacion comunes (igual que ms-categorias)
	private static final Pattern TEXTO_VALIDO = Pattern.compile("^[\\p{L}\\p{N} .,;:()¿?¡!\"'#%&+/_-]*$");

	private EventoRepository eventoRepository;
	private UsuarioClient usuarioClient;
	private CategoriaClient categoriaClient;
	private EspacioClient espacioClient;
	private AgendaClient agendaClient;
	// private UsuarioRepository usuarioRepository; (desactivado: leia la base de David)
	private EventosConfig eventosConfig;
	private InscripcionClient inscripcionClient;
	private NotificacionClient notificacionClient;

	@Override
	public EventoDto createEvento(EventoRegistroDto registroDto, Long usuarioId, String rol) {
		// El organizador sale del token; solo un ADMINISTRADOR puede indicar a otro
		if (!"ADMINISTRADOR".equals(rol) || registroDto.getOrganizador() == null) {
			registroDto.setOrganizador(usuarioId);
		}
		validarRegistro(registroDto);

		// 1 a 3: la categoria, el espacio y el organizador deben existir y poder usarse
		// (en modo independiente se omite la validacion de un servicio que no responde)
		// El organizador se valida al final: lo demas son servicios propios y no dependen de David
		omitirSiNoResponde(() -> validarCategoria(registroDto.getCategoria()));
		// El espacio es opcional (lugar previsto); si viene, debe existir, estar DISPONIBLE y caber el cupo.
		// "Al aire libre" se toma del espacio (si no hay espacio, false)
		if (registroDto.getEspacio() != null) {
			omitirSiNoResponde(() -> validarEspacio(registroDto.getEspacio(), registroDto.getCupoMaximo(),
					registroDto.getEsAlAireLibre(), true));
		}
		omitirSiNoResponde(() -> validarOrganizador(registroDto.getOrganizador()));

		// 4: se guarda el evento en PROGRAMADO (hace falta su id para reservar)
		Evento saved = eventoRepository.save(EventoMapper.mapToEvento(registroDto));

		// Sin fecha: el evento queda registrado sin reserva; el lugar y la fecha se apartan despues en la Agenda
		if (registroDto.getFecha() == null) {
			return conDetalle(saved);
		}

		// 5: se reserva el espacio en ms-agenda; si falla, el evento no debe quedar guardado
		// Antes solo habia eventos de un dia:
		// agendaClient.crearReserva(new ReservaCrearDto(saved.getId(), saved.getEspacio(),
		//		registroDto.getFecha().toString(), registroDto.getHoraInicio().format(FORMATO_HORA),
		//		registroDto.getHoraFin().format(FORMATO_HORA)));
		try {
			if (esDeVariosDias(registroDto)) {
				// Una reserva por dia, del primero al ultimo; si un dia choca, la agenda no guarda ninguna
				agendaClient.crearReservasVariosDias(new ReservaVariosDiasDto(
						saved.getId(),
						saved.getEspacio(),
						registroDto.getFecha().toString(),
						registroDto.getFechaFin().toString(),
						registroDto.getHoraInicio().format(FORMATO_HORA),
						registroDto.getHoraFin().format(FORMATO_HORA)));
			} else {
				agendaClient.crearReserva(new ReservaCrearDto(
						saved.getId(),
						saved.getEspacio(),
						registroDto.getFecha().toString(),
						registroDto.getHoraInicio().format(FORMATO_HORA),
						registroDto.getHoraFin().format(FORMATO_HORA)));
			}
		} catch (FeignException e) {
			// En modo independiente, si ms-agenda no responde el evento se conserva sin reserva
			if (!(eventosConfig.isModoIndependiente() && agendaNoResponde(e))) {
				// Por si la agenda alcanzo a crear la reserva, se intenta liberarla antes de borrar el evento
				try {
					agendaClient.liberarReservasDelEvento(saved.getId());
				} catch (RuntimeException ignorado) {
					// si tampoco responde, no hay mas que hacer
				}
				eventoRepository.deleteById(saved.getId());
				throw errorDeAgenda(e);
			}
		}

		return conDetalle(saved);
	}

	// @Override
	// public EventoDto getEventoById(Long id) {
	// 	return conDetalle(buscarEvento(id));
	// }
	// (23 nov 2026) ESTUDIANTE e INVITADO solo consultan eventos presentes y futuros: un evento pasado,
	// cancelado o sin fecha responde 404 igual que uno que no existe
	@Override
	public EventoDto getEventoById(Long id, String rol) {
		EventoDto evento = conDetalle(buscarEvento(id));
		if (esPublico(rol) && !visibleAlPublico(evento)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El evento no existe con el ID: " + id);
		}
		return evento;
	}

	// Los filtros son opcionales y se pueden combinar; la lista sale ordenada por id
	// @Override
	// public List<EventoDto> getAllEventos(EstadoEvento estado, Long categoria, Long espacio, Long organizador) {
	// 	List<Evento> eventos = eventoRepository.findAll().stream()
	// 			.filter(e -> estado == null || e.getEstado() == estado)
	// 			.filter(e -> categoria == null || categoria.equals(e.getCategoria()))
	// 			.filter(e -> espacio == null || espacio.equals(e.getEspacio()))
	// 			.filter(e -> organizador == null || organizador.equals(e.getOrganizador()))
	// 			.sorted(Comparator.comparing(Evento::getId))
	// 			.collect(Collectors.toList());
	// 	return conHorarios(conNombres(eventos));
	// }
	// (23 nov 2026) Nuevo filtro ?fecha=AAAA-MM-DD (la fecha viene de ms-agenda, por eso se filtra despues de pedirla)
	// y la vista de ESTUDIANTE e INVITADO (solo presentes y futuros)
	@Override
	public List<EventoDto> getAllEventos(EstadoEvento estado, Long categoria, Long espacio, Long organizador,
			String fecha, String rol) {
		String dia = validarFechaFiltro(fecha);
		List<Evento> eventos = eventoRepository.findAll().stream()
				.filter(e -> categoria == null || categoria.equals(e.getCategoria()))
				.filter(e -> organizador == null || organizador.equals(e.getOrganizador()))
				.sorted(Comparator.comparing(Evento::getId))
				.collect(Collectors.toList());
		// (25 nov 2026) El espacio se filtra despues de pedir los horarios: un evento registrado sin lugar tiene el
		// espacio de su reserva en la agenda (no el guardado aqui), y antes no aparecia con ?espacio=
		// El estado tambien: al pedir el horario un evento que ya termino pasa a FINALIZADO
		return paraRol(conHorarios(conNombres(eventos)), rol).stream()
				.filter(e -> estado == null || e.getEstado() == estado)
				.filter(e -> espacio == null || espacio.equals(e.getEspacio()))
				.filter(e -> dia == null || esDelDia(e, dia))
				.collect(Collectors.toList());
	}

	// @Override
	// public List<EventoDto> buscarEventosPorTitulo(String titulo) {
	// 	return conHorarios(conNombres(eventoRepository.findByTituloContainingIgnoreCase(titulo.trim())));
	// }
	@Override
	public List<EventoDto> buscarEventosPorTitulo(String titulo, String rol) {
		return paraRol(conHorarios(conNombres(eventoRepository.findByTituloContainingIgnoreCase(titulo.trim()))), rol);
	}

	// Un evento solo guarda el id del espacio: se piden a ms-espacios los ids de los lugares que coinciden
	// @Override
	// public List<EventoDto> buscarEventosPorLugar(String lugar) {
	@Override
	public List<EventoDto> buscarEventosPorLugar(String lugar, String rol) {
		List<EspacioDto> espacios = consultar(() -> espacioClient.buscarEspaciosPorNombre(lugar.trim()),
				"No se encontraron espacios con ese nombre", "espacios");
		List<Long> ids = espacios.stream().map(EspacioDto::getId).collect(Collectors.toList());
		if (ids.isEmpty()) {
			return List.of();
		}
		// return conHorarios(conNombres(eventoRepository.findByEspacioIn(ids)));
		// return paraRol(conHorarios(conNombres(eventoRepository.findByEspacioIn(ids))), rol);
		// (25 nov 2026) Tambien los eventos registrados sin lugar cuyo espacio es el de su reserva en la agenda
		List<Evento> todos = eventoRepository.findAll().stream()
				.sorted(Comparator.comparing(Evento::getId))
				.collect(Collectors.toList());
		return paraRol(conHorarios(conNombres(todos)), rol).stream()
				.filter(e -> e.getEspacio() != null && ids.contains(e.getEspacio()))
				.collect(Collectors.toList());
	}

	// ── Consulta de ESTUDIANTE e INVITADO (23 nov 2026): solo eventos presentes y futuros ──
	private static final List<String> ROLES_PUBLICO = List.of("ESTUDIANTE", "INVITADO");

	private boolean esPublico(String rol) {
		return rol != null && ROLES_PUBLICO.contains(rol);
	}

	// ORGANIZADOR y ADMINISTRADOR ven todo; ESTUDIANTE e INVITADO solo lo que esta por venir
	private List<EventoDto> paraRol(List<EventoDto> eventos, String rol) {
		if (!esPublico(rol)) {
			return eventos;
		}
		return eventos.stream().filter(this::visibleAlPublico).collect(Collectors.toList());
	}

	// Se ve si no esta cancelado ni finalizado, ya tiene fecha apartada y su ultimo dia es hoy o despues
	private boolean visibleAlPublico(EventoDto e) {
		if (e.getEstado() == EstadoEvento.CANCELADO || e.getEstado() == EstadoEvento.FINALIZADO) {
			return false;
		}
		if (e.getFecha() == null || Boolean.TRUE.equals(e.getReservaLiberada())) {
			return false;
		}
		String fin = e.getFechaFin() != null ? e.getFechaFin() : e.getFecha();
		return fin.compareTo(LocalDate.now(ZONA).toString()) >= 0;
	}

	// Un evento de varios dias cuenta en cualquier dia entre su fecha y su fechaFin
	private boolean esDelDia(EventoDto e, String dia) {
		if (e.getFecha() == null) {
			return false;
		}
		String fin = e.getFechaFin() != null ? e.getFechaFin() : e.getFecha();
		return e.getFecha().compareTo(dia) <= 0 && fin.compareTo(dia) >= 0;
	}

	// null = sin filtro; si viene, debe ser una fecha real con formato AAAA-MM-DD
	private String validarFechaFiltro(String fecha) {
		if (fecha == null || fecha.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(fecha.trim()).toString();
		} catch (RuntimeException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha debe tener el formato AAAA-MM-DD");
		}
	}

	@Override
	public EventoDto updateEvento(Long id, EventoDto updateEvento, Long usuarioId, String rol) {
		Evento evento = buscarEvento(id);
		validarPropietario(evento, usuarioId, rol);
		validarEditable(evento);

		// Solo un ADMINISTRADOR puede cambiar el organizador
		if (!"ADMINISTRADOR".equals(rol)) {
			updateEvento.setOrganizador(evento.getOrganizador());
		}

		if (updateEvento.getTitulo() == null || updateEvento.getTitulo().isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El titulo del evento es obligatorio");
		}
		validarTextos(updateEvento.getTitulo(), updateEvento.getDescripcion());
		if (updateEvento.getCupoMaximo() == null || updateEvento.getCupoMaximo() <= 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El cupo maximo debe ser mayor que 0");
		}
		if (updateEvento.getCategoria() == null || updateEvento.getOrganizador() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La categoria y el organizador son obligatorios");
		}
		// Para cambiar de espacio se usa PATCH /ubicacion, que tambien mueve la reserva.
		// (22 nov 2026) Mientras el evento no tenga reserva vigente, el lugar previsto si se cambia (o se quita) aqui
		// Si no se envia el espacio se conserva (como esAlAireLibre)
		// boolean cambiaEspacio = updateEvento.getEspacio() != null && !updateEvento.getEspacio().equals(evento.getEspacio());
		// (23 nov 2026) Lugar que tiene hoy el evento: el suyo o, si se registro sin lugar, el de su reserva en la Agenda
		// (es el que muestra el GET y el que el front reenvia al editar)
		Long espacioActual = evento.getEspacio() != null ? evento.getEspacio() : conDetalle(evento).getEspacio();
		boolean cambiaEspacio = updateEvento.getEspacio() != null && !updateEvento.getEspacio().equals(espacioActual);
		// if (cambiaEspacio && !sinReservaVigente(id)) {
		// (23 nov 2026) El lugar ya no se cambia con PUT en ningun caso: se aparta en la Agenda o se mueve con /ubicacion.
		// Mandar el mismo espacio (o no mandarlo) si se acepta, para que el front pueda reenviar el evento completo
		if (cambiaEspacio) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"El lugar no se cambia al editar: se aparta en la Agenda o se cambia con PATCH /api/v1/eventos/{id}/ubicacion");
		}
		// Si no se envia esAlAireLibre se conserva el del evento
		// Boolean esAlAireLibre = updateEvento.getEsAlAireLibre() != null ? updateEvento.getEsAlAireLibre()
		// 		: (evento.getEsAlAireLibre() != null ? evento.getEsAlAireLibre() : Boolean.FALSE);
		// (23 nov 2026) "Al aire libre" sale del lugar, no del cuerpo: se conserva el del evento
		Boolean esAlAireLibre = evento.getEsAlAireLibre() != null ? evento.getEsAlAireLibre() : Boolean.FALSE;
		Long espacioNuevo = cambiaEspacio ? updateEvento.getEspacio() : evento.getEspacio();

		if (!updateEvento.getOrganizador().equals(evento.getOrganizador())) {
			validarOrganizador(updateEvento.getOrganizador());
		}
		if (!updateEvento.getCategoria().equals(evento.getCategoria())) {
			validarCategoria(updateEvento.getCategoria());
		}
		// La capacidad y el tipo de lugar se revisan contra el espacio actual (sin exigir que siga DISPONIBLE);
		// un lugar previsto nuevo si debe estar DISPONIBLE y su "al aire libre" pasa al evento. Sin espacio no se revisa
		// validarEspacio(evento.getEspacio(), updateEvento.getCupoMaximo(), esAlAireLibre, false);
		// if (espacioNuevo != null) {
		// 	EspacioDto espacio = validarEspacio(espacioNuevo, updateEvento.getCupoMaximo(), cambiaEspacio ? null : esAlAireLibre, cambiaEspacio);
		// 	if (cambiaEspacio) {
		// 		esAlAireLibre = Boolean.TRUE.equals(espacio.getEsAlAireLibre());
		// 	}
		// } else {
		// 	esAlAireLibre = Boolean.FALSE;
		// }
		// evento.setEspacio(espacioNuevo);
		// (23 nov 2026) El cupo si es de Eventos: debe caber en el lugar que tiene (el suyo o el de la Agenda), sin exigir
		// que siga DISPONIBLE. El lugar no cambia aqui (ni se guarda el de la reserva)
		if (espacioActual != null) {
			validarEspacio(espacioActual, updateEvento.getCupoMaximo(), null, false);
		}
		evento.setEspacio(espacioNuevo);

		evento.setTitulo(updateEvento.getTitulo().trim());
		evento.setDescripcion(updateEvento.getDescripcion());
		evento.setCategoria(updateEvento.getCategoria());
		evento.setOrganizador(updateEvento.getOrganizador());
		evento.setCupoMaximo(updateEvento.getCupoMaximo());
		evento.setEsAlAireLibre(esAlAireLibre);

		Evento updated = eventoRepository.save(evento);
		return conDetalle(updated);
	}

	@Override
	public EventoDto cambiarEstado(Long id, CambioEstadoDto cambioEstadoDto, Long usuarioId, String rol) {
		if (cambioEstadoDto.getEstado() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El estado del evento es obligatorio");
		}
		// Estos dos estados mueven la reserva en la agenda, por eso tienen su propio endpoint
		if (cambioEstadoDto.getEstado() == EstadoEvento.REPROGRAMADO) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Para reprogramar use PATCH /api/v1/eventos/{id}/reprogramar con la nueva fecha y horario");
		}
		if (cambioEstadoDto.getEstado() == EstadoEvento.CAMBIO_UBICACION) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Para cambiar de ubicacion use PATCH /api/v1/eventos/{id}/ubicacion con el nuevo espacio");
		}
		Evento evento = buscarEvento(id);
		validarPropietario(evento, usuarioId, rol);
		validarEditable(evento);

		// Si ya esta en ese estado no cambia nada
		if (cambioEstadoDto.getEstado() == evento.getEstado()) {
			return conDetalle(evento);
		}
		validarTransicion(evento, cambioEstadoDto.getEstado());
		if (cambioEstadoDto.getEstado() == EstadoEvento.FINALIZADO) {
			validarYaEmpezo(evento);
			// Un evento de varios dias que termina antes: se liberan los dias que aun no llegan
			// (los ya ocurridos se conservan como historial); si la agenda falla, el estado no cambia
			omitirSiNoResponde(() -> liberarReservasFuturas(id));
		}

		// Al cancelar se libera la reserva en ms-agenda; si falla, el estado no cambia
		if (cambioEstadoDto.getEstado() == EstadoEvento.CANCELADO) {
			// (23 nov 2026) Un evento que ya se realizo no se cancela (la agenda conserva sus reservas): se finaliza
			validarNoTermino(evento);
			omitirSiNoResponde(() -> liberarReservas(id));
		}

		evento.setEstado(cambioEstadoDto.getEstado());
		Evento updated = eventoRepository.save(evento);
		// return conDetalle(updated);
		EventoDto respuesta = conDetalle(updated);
		// Escenario 4 del PDF: al cancelar se avisa a los inscritos
		if (cambioEstadoDto.getEstado() == EstadoEvento.CANCELADO) {
			avisarInscritos(respuesta, "Evento cancelado: " + respuesta.getTitulo(),
					"El evento \"" + respuesta.getTitulo() + "\", programado" + textoCuando(respuesta) + ", fue cancelado.");
		}
		return respuesta;
	}

	// Primero se mueve la reserva en la agenda (que revisa el traslape) y despues se guarda el evento
	@Override
	public EventoDto reprogramar(Long id, ReprogramarDto reprogramarDto, Long usuarioId, String rol) {
		if (reprogramarDto.getFecha() == null || reprogramarDto.getHoraInicio() == null
				|| reprogramarDto.getHoraFin() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"La fecha, la hora de inicio y la hora de fin son obligatorias");
		}
		if (!reprogramarDto.getHoraFin().isAfter(reprogramarDto.getHoraInicio())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"La hora de fin debe ser mayor que la hora de inicio");
		}
		validarHorario(reprogramarDto.getHoraInicio(), reprogramarDto.getHoraFin());
		validarFechaNoPasada(reprogramarDto.getFecha());
		// (25 nov 2026) Si es hoy, la hora de inicio tampoco puede haber pasado (el front ya lo revisaba; Postman no)
		validarHoraNoPasada(reprogramarDto.getFecha(), reprogramarDto.getHoraInicio());
		Evento evento = buscarEvento(id);
		validarPropietario(evento, usuarioId, rol);
		validarEditable(evento);

		String fecha = reprogramarDto.getFecha().toString();
		String horaInicio = reprogramarDto.getHoraInicio().format(FORMATO_HORA);
		String horaFin = reprogramarDto.getHoraFin().format(FORMATO_HORA);
		Evento guardado;
		if (sinReservaVigente(id)) {
			// Su reserva se libero fuera de Eventos (por ejemplo, desde Reservas de la agenda): se aparta una nueva
			guardado = reservarDeNuevo(evento, fecha, horaInicio, horaFin);
		} else {
			// Solo eventos de un dia: reservaActivaDe responde 409 si el evento dura varios dias
			ReservaDto actual = reservaActivaDe(id);
			// (25 nov 2026) Un evento que ya se realizo no se reprograma (se finaliza), y moverlo a la misma fecha y
			// horario no es un cambio: no se marca REPROGRAMADO ni se avisa a los inscritos
			validarNoHaTerminado(List.of(actual), "no se puede reprogramar, solo finalizar");
			if (fecha.equals(actual.getFecha()) && horaInicio.equals(hhmm(actual.getHoraInicio()))
					&& horaFin.equals(hhmm(actual.getHoraFin()))) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"La nueva fecha y horario son iguales a los actuales");
			}
			// Antes: moverReserva(evento, actual, evento.getEspacio(), fecha, horaInicio, horaFin, REPROGRAMADO, ...)
			// guardado = moverReservas(evento, List.of(actual), evento.getEspacio(), fecha, horaInicio, horaFin,
			// 		EstadoEvento.REPROGRAMADO, evento.getEsAlAireLibre());
			// (23 nov 2026) Si el evento se registro sin lugar y David se lo aparto en la Agenda, el lugar es el de su
			// reserva (antes se mandaba el espacio vacio y la agenda respondia 400 "Faltan datos de la reserva")
			Long lugar = evento.getEspacio() != null ? evento.getEspacio() : actual.getEspacioId();
			// "Al aire libre" tambien sale de ese lugar, no del valor guardado
			Boolean aireLibre = esAlAireLibreReal(evento);
			guardado = moverReservas(evento, List.of(actual), lugar, fecha, horaInicio, horaFin,
					EstadoEvento.REPROGRAMADO, aireLibre);
		}
		// return conDetalle(guardado);
		EventoDto respuesta = conDetalle(guardado);
		avisarInscritos(respuesta, "Evento reprogramado: " + respuesta.getTitulo(),
				"El evento \"" + respuesta.getTitulo() + "\" cambió de fecha u horario. Ahora será" + textoCuando(respuesta) + ".");
		return respuesta;
	}

	// El evento toma el esAlAireLibre del espacio nuevo (por ejemplo, de la cancha a un auditorio)
	@Override
	public EventoDto cambiarUbicacion(Long id, CambioUbicacionDto cambioUbicacionDto, Long usuarioId, String rol) {
		if (cambioUbicacionDto.getEspacio() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El espacio es obligatorio");
		}
		Evento evento = buscarEvento(id);
		validarPropietario(evento, usuarioId, rol);
		validarEditable(evento);
		// if (cambioUbicacionDto.getEspacio().equals(evento.getEspacio())) {
		// 	throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El evento ya esta en ese espacio");
		// }
		// (23 nov 2026) Se compara con el lugar de sus reservas: el evento puede no tener lugar propio si se lo aparto la Agenda
		// List<ReservaDto> activas = reservasActivasDe(id);
		// (25 nov 2026) Solo se mueven los dias que aun no terminan: los ya realizados se quedan donde ocurrieron
		// (cuentan para la asistencia). Si ya terminaron todos, el evento ya se realizo y no cambia de lugar
		List<ReservaDto> todas = reservasActivasDe(id);
		validarNoHaTerminado(todas, "no se puede cambiar de lugar, solo finalizar");
		LocalDateTime ahora = LocalDateTime.now(ZONA);
		List<ReservaDto> activas = todas.stream()
				.filter(r -> finDe(r) == null || finDe(r).isAfter(ahora))
				.collect(Collectors.toList());
		boolean mismoLugar = cambioUbicacionDto.getEspacio().equals(evento.getEspacio())
				|| (evento.getEspacio() == null && activas.stream().allMatch(r -> cambioUbicacionDto.getEspacio().equals(r.getEspacioId())));
		if (mismoLugar) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El evento ya esta en ese espacio");
		}

		EspacioDto nuevo = validarEspacio(cambioUbicacionDto.getEspacio(), evento.getCupoMaximo(), null, true);

		// Antes solo eventos de un dia:
		// ReservaDto actual = reservaActivaDe(id);
		// Evento guardado = moverReserva(evento, actual, cambioUbicacionDto.getEspacio(),
		//		actual.getFecha(), actual.getHoraInicio(), actual.getHoraFin(), CAMBIO_UBICACION, ...);
		// Ahora se mueven todos sus dias al espacio nuevo, cada uno con su misma fecha y horario
		// (caso del clima: un torneo de varios dias pasa de la cancha al auditorio)
		// List<ReservaDto> activas = reservasActivasDe(id);
		Evento guardado = moverReservas(evento, activas, cambioUbicacionDto.getEspacio(),
				null, null, null,
				EstadoEvento.CAMBIO_UBICACION, Boolean.TRUE.equals(nuevo.getEsAlAireLibre()));
		// return conDetalle(guardado);
		EventoDto respuesta = conDetalle(guardado);
		avisarInscritos(respuesta, "Cambio de lugar: " + respuesta.getTitulo(),
				"El evento \"" + respuesta.getTitulo() + "\" cambió de lugar. Ahora será" + textoCuando(respuesta) + ".");
		return respuesta;
	}

	// ---------- Aviso a los inscritos (Escenario 4 del PDF) ----------
	// "Cuando el organizador cancele o reprograme un evento, el sistema debera generar la notificacion
	// correspondiente para los usuarios inscritos". Se piden los inscritos a ms-inscripciones y se manda una
	// notificacion por estudiante a ms-notificaciones. Como en ms-autenticacion de David, el aviso no bloquea:
	// el evento ya quedo cambiado y, si un servicio no responde, se informa en el campo aviso de la respuesta
	private void avisarInscritos(EventoDto evento, String titulo, String mensaje) {
		if (!eventosConfig.isNotificarInscritos()) {
			return;
		}
		List<Long> estudiantes;
		try {
			estudiantes = inscritosDe(evento.getId());
		} catch (FeignException.NotFound e) {
			// Antes un 404 se tomaba como "sin inscritos"; pero la ruta de Inscripciones aun no esta confirmada,
			// y si es otra tambien responde 404: se avisa para no ocultar que no se le aviso a nadie
			evento.setAviso("El evento se actualizo, pero no se pudo avisar a los inscritos: el servicio de inscripciones respondio 404 (revisar andrea.ruta.inscritos)");
			return;
		} catch (IllegalStateException e) {
			evento.setAviso("El evento se actualizo, pero no se pudo avisar a los inscritos: " + e.getMessage());
			return;
		} catch (RuntimeException e) {
			evento.setAviso("El evento se actualizo, pero no se pudo avisar a los inscritos: el servicio de inscripciones no respondio");
			return;
		}
		int enviados = 0;
		for (Long estudiante : estudiantes) {
			try {
				notificacionClient.crearNotificacion(new NotificacionDto(estudiante, titulo, mensaje, "EMAIL", evento.getId()));
				enviados++;
			} catch (RuntimeException e) {
				// Un 4xx es de ese estudiante (por ejemplo, ya no existe): se sigue con los demas.
				// Si el servicio no responde no se insiste (cada intento esperaria el tiempo limite)
				// Antes solo se atrapaba FeignException; otro error habria dado 500 con el evento ya cambiado
				boolean rechazo = e instanceof FeignException f && f.status() >= 400 && f.status() < 500;
				if (!rechazo) {
					break;
				}
			}
		}
		if (enviados < estudiantes.size()) {
			evento.setAviso("El evento se actualizo, pero no se pudo avisar a " + (estudiantes.size() - enviados) + " de "
					+ estudiantes.size() + " inscritos: el servicio de notificaciones no los acepto o no respondio");
		}
	}

	// Ids de los estudiantes con inscripcion vigente (INSCRITO o EN_LISTA_ESPERA; las CANCELADO no).
	// El id puede venir como numero o como objeto con id.
	// IllegalStateException si hay inscripciones vigentes pero ninguna trae el campo estudiante o estudianteId
	// (Andrea uso otro nombre): asi no se queda nadie sin aviso sin que se sepa
	private List<Long> inscritosDe(Long eventoId) {
		List<Map<String, Object>> inscripciones = inscripcionClient.getInscripcionesPorEvento(eventoId);
		// Antes: 404 = sin inscritos (ahora se informa en avisarInscritos)
		// } catch (FeignException.NotFound e) {
		//	return List.of();
		// }
		int vigentes = 0;
		List<Long> ids = new ArrayList<>();
		for (Map<String, Object> inscripcion : inscripciones == null ? List.<Map<String, Object>>of() : inscripciones) {
			if ("CANCELADO".equals(String.valueOf(inscripcion.get("estado")))) {
				continue;
			}
			vigentes++;
			Long id = idDe(inscripcion.get("estudiante"));
			if (id == null) {
				id = idDe(inscripcion.get("estudianteId"));
			}
			if (id != null && !ids.contains(id)) {
				ids.add(id);
			}
		}
		if (vigentes > 0 && ids.isEmpty()) {
			throw new IllegalStateException("las inscripciones no traen el campo estudiante ni estudianteId");
		}
		return ids;
	}

	private Long idDe(Object valor) {
		if (valor instanceof Number numero) {
			return numero.longValue();
		}
		if (valor instanceof Map<?, ?> objeto) {
			return idDe(objeto.get("id"));
		}
		if (valor instanceof String texto && texto.matches("[0-9]+")) {
			return Long.valueOf(texto);
		}
		return null;
	}

	// " el 23/11/2026 de 10:00 a 12:00 en Aula P101" (o del 23/11/2026 al 25/11/2026 si es de varios dias)
	private String textoCuando(EventoDto e) {
		StringBuilder texto = new StringBuilder();
		if (e.getFecha() != null) {
			String fecha = fechaCorta(e.getFecha());
			texto.append(e.getFechaFin() != null && !e.getFechaFin().equals(e.getFecha())
					? " del " + fecha + " al " + fechaCorta(e.getFechaFin())
					: " el " + fecha);
			if (e.getHoraInicio() != null && e.getHoraFin() != null) {
				texto.append(" de ").append(e.getHoraInicio()).append(" a ").append(e.getHoraFin());
			}
		}
		if (e.getEspacioNombre() != null) {
			texto.append(" en ").append(e.getEspacioNombre());
		}
		return texto.toString();
	}

	private String fechaCorta(String iso) {
		try {
			return LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
		} catch (RuntimeException e) {
			return iso;
		}
	}

	// true si el evento no tiene ninguna reserva vigente en la agenda (503 si la agenda no responde)
	private boolean sinReservaVigente(Long eventoId) {
		try {
			return reservasDe(eventoId).stream().allMatch(r -> "LIBERADA".equals(r.getEstado()));
		} catch (FeignException e) {
			throw errorDeAgenda(e);
		}
	}

	// Reprogramar un evento vigente que se quedo sin reserva: se revisa que su espacio siga disponible
	// y se le pide a la agenda una reserva nueva (la agenda revisa el traslape); el evento queda REPROGRAMADO
	private Evento reservarDeNuevo(Evento evento, String fecha, String horaInicio, String horaFin) {
		if (evento.getEspacio() == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El evento aun no tiene lugar ni fecha: apartalos primero en Reservas de la agenda");
		}
		validarEspacio(evento.getEspacio(), evento.getCupoMaximo(), null, true);
		ReservaDto nueva;
		try {
			nueva = agendaClient.crearReserva(new ReservaCrearDto(evento.getId(), evento.getEspacio(), fecha, horaInicio, horaFin));
		} catch (FeignException e) {
			throw errorDeAgenda(e);
		}
		try {
			evento.setEstado(EstadoEvento.REPROGRAMADO);
			return eventoRepository.save(evento);
		} catch (RuntimeException e) {
			// Si no se pudo guardar el evento, no se deja apartado el espacio
			try {
				agendaClient.liberarReserva(nueva.getId());
			} catch (RuntimeException ignorado) {
				// no se pudo liberar
			}
			throw e;
		}
	}

	// Las reservas vigentes del evento (las no liberadas), de la primera fecha a la ultima; 409 si no tiene
	private List<ReservaDto> reservasActivasDe(Long eventoId) {
		List<ReservaDto> activas;
		try {
			activas = reservasDe(eventoId).stream()
					.filter(r -> !"LIBERADA".equals(r.getEstado()))
					.sorted(Comparator.comparing(ReservaDto::getFecha))
					.collect(Collectors.toList());
		} catch (FeignException e) {
			throw errorDeAgenda(e);
		}
		if (activas.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "El evento no tiene una reserva vigente en la agenda");
		}
		return activas;
	}

	// Para reprogramar: el evento debe tener una sola reserva vigente (ser de un dia)
	private ReservaDto reservaActivaDe(Long eventoId) {
		List<ReservaDto> activas = reservasActivasDe(eventoId);
		if (activas.size() > 1) {
			// Antes: "El evento tiene reservas de varios dias: no se puede mover con este endpoint"
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El evento dura varios dias (del " + activas.get(0).getFecha() + " al "
							+ activas.get(activas.size() - 1).getFecha()
							+ "): para cambiar sus fechas, cancelalo y registralo de nuevo");
		}
		return activas.get(0);
	}

	// Antes se movia una sola reserva (eventos de un dia):
	// private Evento moverReserva(Evento evento, ReservaDto actual, Long espacioNuevo, String fecha,
	//		String horaInicio, String horaFin, EstadoEvento estadoNuevo, Boolean esAlAireLibreNuevo) { ... }
	// Ahora se mueven todas las reservas recibidas. fecha, horaInicio y horaFin en null = cada reserva conserva las suyas.
	// Si la agenda rechaza un dia (por ejemplo, choca en el espacio nuevo) o el evento no se guarda,
	// se regresan a como estaban los dias que ya se habian movido y el evento no cambia
	private Evento moverReservas(Evento evento, List<ReservaDto> actuales, Long espacioNuevo, String fecha,
			String horaInicio, String horaFin, EstadoEvento estadoNuevo, Boolean esAlAireLibreNuevo) {
		List<ReservaDto> movidas = new ArrayList<>();
		try {
			for (ReservaDto actual : actuales) {
				agendaClient.actualizarReserva(actual.getId(), new ReservaCrearDto(evento.getId(), espacioNuevo,
						fecha != null ? fecha : actual.getFecha(),
						horaInicio != null ? horaInicio : actual.getHoraInicio(),
						horaFin != null ? horaFin : actual.getHoraFin()));
				movidas.add(actual);
			}
		} catch (FeignException e) {
			regresarReservas(evento, movidas);
			throw errorDeAgenda(e);
		}
		try {
			evento.setEspacio(espacioNuevo);
			evento.setEsAlAireLibre(esAlAireLibreNuevo);
			evento.setEstado(estadoNuevo);
			return eventoRepository.save(evento);
		} catch (RuntimeException e) {
			regresarReservas(evento, movidas);
			throw e;
		}
	}

	// Regresa cada reserva a su espacio, fecha y horario de antes (si alguna no se puede, queda el error original)
	private void regresarReservas(Evento evento, List<ReservaDto> reservas) {
		for (ReservaDto r : reservas) {
			try {
				agendaClient.actualizarReserva(r.getId(), new ReservaCrearDto(evento.getId(),
						r.getEspacioId(), r.getFecha(), r.getHoraInicio(), r.getHoraFin()));
			} catch (RuntimeException ignorado) {
				// no se pudo regresar esta reserva
			}
		}
	}

	// Al finalizar: libera las reservas vigentes de los dias posteriores a hoy (hora de Mexico)
	private void liberarReservasFuturas(Long eventoId) {
		String hoy = LocalDate.now(ZONA).toString();
		try {
			for (ReservaDto r : reservasDe(eventoId)) {
				if (!"LIBERADA".equals(r.getEstado()) && r.getFecha() != null && r.getFecha().compareTo(hoy) > 0) {
					agendaClient.liberarReserva(r.getId());
				}
			}
		} catch (FeignException e) {
			throw errorDeAgenda(e);
		}
	}

	// En modo independiente, un servicio que no responde (503) no impide registrar ni cancelar
	private void omitirSiNoResponde(Runnable validacion) {
		try {
			validacion.run();
		} catch (ResponseStatusException e) {
			boolean noResponde = e.getStatusCode() == HttpStatus.SERVICE_UNAVAILABLE;
			if (!(eventosConfig.isModoIndependiente() && noResponde)) {
				throw e;
			}
		}
	}

	private EventoDto conNombres(EventoDto evento) {
		completarNombres(List.of(evento));
		return evento;
	}

	private List<EventoDto> conNombres(List<Evento> eventos) {
		List<EventoDto> dtos = eventos.stream()
				.map(EventoMapper::mapToEventoDto)
				.collect(Collectors.toList());
		completarNombres(dtos);
		return dtos;
	}

	// Pide a los otros servicios el nombre de la categoria, el espacio y el organizador de cada evento.
	// Si un servicio no responde (o el registro ya no existe), esos nombres quedan en null.
	// (2 dic 2026) Las consultas se hacen al mismo tiempo (una por cada id distinto), no una por una
	private void completarNombres(List<EventoDto> eventos) {
		Map<Long, CompletableFuture<String>> categorias = new HashMap<>();
		Map<Long, CompletableFuture<String>> espacios = new HashMap<>();
		Map<Long, CompletableFuture<String>> organizadores = new HashMap<>();
		for (EventoDto evento : eventos) {
			pedirNombre(categorias, evento.getCategoria(), CATEGORIAS_RECORDADAS,
					id -> categoriaClient.getCategoriaById(id).getNombre());
			pedirNombre(espacios, evento.getEspacio(), ESPACIOS_RECORDADOS,
					id -> espacioClient.getEspacioById(id).getNombre());
			// El organizador no se recuerda: se pide siempre a ms-usuarios
			pedirNombre(organizadores, evento.getOrganizador(), null, id -> {
				UsuarioDto usuario = obtenerUsuario(id);
				if (usuario == null) {
					return null;
				}
				return usuario.getApellidos() == null ? usuario.getNombre() : usuario.getNombre() + " " + usuario.getApellidos();
			});
		}
		for (EventoDto evento : eventos) {
			evento.setCategoriaNombre(nombreDe(categorias, evento.getCategoria()));
			evento.setEspacioNombre(nombreDe(espacios, evento.getEspacio()));
			evento.setOrganizadorNombre(nombreDe(organizadores, evento.getOrganizador()));
		}
	}

	// Lanza la consulta del nombre una sola vez por id; si falla, el nombre queda en null.
	// Con recordados (puede ser null), primero se usa el nombre guardado si sigue vigente
	private void pedirNombre(Map<Long, CompletableFuture<String>> pedidos, Long id,
			Map<Long, NombreRecordado> recordados, Function<Long, String> consulta) {
		if (id == null || pedidos.containsKey(id)) {
			return;
		}
		if (recordados != null) {
			NombreRecordado guardado = recordados.get(id);
			if (guardado != null && guardado.hasta() > System.currentTimeMillis()) {
				pedidos.put(id, CompletableFuture.completedFuture(guardado.nombre()));
				return;
			}
		}
		pedidos.put(id, enParalelo(() -> {
			try {
				String nombre = consulta.apply(id);
				// Solo se recuerda un nombre real; si no existe o el servicio fallo, se vuelve a pedir la proxima vez
				if (recordados != null && nombre != null) {
					recordados.put(id, new NombreRecordado(nombre, System.currentTimeMillis() + VIGENCIA_NOMBRES_MS));
				}
				return nombre;
			} catch (RuntimeException e) {
				return null;
			}
		}));
	}

	private String nombreDe(Map<Long, CompletableFuture<String>> pedidos, Long id) {
		return id == null ? null : pedidos.get(id).join();
	}

	// Ejecuta la consulta en otro hilo con los datos de la misma peticion, para que Feign reenvie el token
	private <T> CompletableFuture<T> enParalelo(Supplier<T> consulta) {
		RequestAttributes peticion = RequestContextHolder.getRequestAttributes();
		return CompletableFuture.supplyAsync(() -> {
			RequestContextHolder.setRequestAttributes(peticion);
			try {
				return consulta.get();
			} finally {
				RequestContextHolder.resetRequestAttributes();
			}
		}, CONSULTAS);
	}

	private Evento buscarEvento(Long id) {
		return eventoRepository.findById(id)
				.orElseThrow(() -> new ResponseStatusException(
						HttpStatus.NOT_FOUND, "El evento no existe con el ID: " + id));
	}

	// Solo el organizador del evento o un ADMINISTRADOR puede modificarlo
	private void validarPropietario(Evento evento, Long usuarioId, String rol) {
		if (!"ADMINISTRADOR".equals(rol) && !usuarioId.equals(evento.getOrganizador())) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN,
					"Solo el organizador del evento o un administrador puede modificarlo");
		}
	}

	// Un evento cancelado o finalizado ya no cambia
	private void validarEditable(Evento evento) {
		if (evento.getEstado() == EstadoEvento.CANCELADO || evento.getEstado() == EstadoEvento.FINALIZADO) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El evento esta " + evento.getEstado() + " y ya no se puede modificar");
		}
	}

	// El evento con los nombres de categoria, espacio y organizador y con su fecha y horario
	private EventoDto conDetalle(Evento evento) {
		return conHorario(conNombres(EventoMapper.mapToEventoDto(evento)));
	}

	// La fecha y el horario se piden a ms-agenda; si no responde quedan en null.
	// fecha es el primer dia y fechaFin el ultimo (iguales en un evento de un dia).
	// Se usan las reservas vigentes; un evento cancelado (todas liberadas) muestra los dias que tenia
	private EventoDto conHorario(EventoDto evento) {
		try {
			ponerHorario(evento);
		} catch (FeignException e) {
			// la agenda no responde: fecha y horario quedan en null
		}
		return evento;
	}

	// La lista tambien trae fecha y horario (antes solo el detalle): una consulta a la agenda por evento.
	// (2 dic 2026) Las consultas a la agenda se hacen al mismo tiempo; antes se hacian una por una y la lista
	// tardaba varios segundos. Si la agenda no responde, las fechas de esos eventos quedan en null
	private List<EventoDto> conHorarios(List<EventoDto> eventos) {
		if (System.currentTimeMillis() < agendaCaidaHasta) {
			return eventos;
		}
		List<CompletableFuture<List<ReservaDto>>> pedidos = eventos.stream()
				.map(evento -> enParalelo(() -> reservasDe(evento.getId())))
				.collect(Collectors.toList());
		for (int i = 0; i < eventos.size(); i++) {
			List<ReservaDto> reservas;
			try {
				reservas = pedidos.get(i).join();
			} catch (CompletionException e) {
				if (e.getCause() instanceof FeignException falla && agendaNoResponde(falla)) {
					agendaCaidaHasta = System.currentTimeMillis() + PAUSA_AGENDA_CAIDA_MS;
				}
				continue;
			}
			ponerHorario(eventos.get(i), reservas);
		}
		return eventos;
	}

	// Llena fecha, fechaFin, horaInicio y horaFin con las reservas del evento (lanza FeignException si la agenda falla)
	private void ponerHorario(EventoDto evento) {
		ponerHorario(evento, reservasDe(evento.getId()));
	}

	private void ponerHorario(EventoDto evento, List<ReservaDto> reservas) {
		// Antes se tomaba una sola reserva:
		// ReservaDto reserva = reservas.stream().filter(r -> !"LIBERADA".equals(r.getEstado())).findFirst()
		//		.orElse(reservas.isEmpty() ? null : reservas.get(reservas.size() - 1));
		List<ReservaDto> vigentes = reservas.stream()
				.filter(r -> !"LIBERADA".equals(r.getEstado()))
				.collect(Collectors.toList());
		// Antes: List<ReservaDto> dias = (vigentes.isEmpty() ? reservas : vigentes).stream()
		// Las reservas liberadas solo se muestran en un evento cancelado o finalizado (sus dias como historial).
		// Si el evento sigue vigente y no tiene reservas vigentes, su reserva se libero fuera de Eventos
		// (por ejemplo, desde Reservas de la agenda): no se muestra una fecha que ya no esta apartada
		// (25 nov 2026) Si ya paso la fecha y hora de fin de su ultima reserva, el evento queda FINALIZADO.
		// Se hace al consultarlo porque la agenda pide un token de sesion: una tarea programada no tendria uno
		finalizarSiYaTermino(evento, vigentes);
		boolean terminado = evento.getEstado() == EstadoEvento.CANCELADO || evento.getEstado() == EstadoEvento.FINALIZADO;
		evento.setReservaLiberada(!terminado && vigentes.isEmpty() && !reservas.isEmpty());
		// Historial de un evento terminado: solo su ultima reserva (o sus ultimos dias, si era de varios dias).
		// Si se reprogramo despues de que su reserva se libero afuera, tiene una reserva vieja que ya no cuenta
		// List<ReservaDto> dias = (!vigentes.isEmpty() ? vigentes : terminado ? ultimasReservas(reservas) : List.<ReservaDto>of()).stream()
		// (23 nov 2026) Al cancelar, la agenda conserva RESERVADA los dias pasados o en curso y libera solo los que faltan:
		// un evento CANCELADO muestra todos sus dias (los conservados y los liberados), no solo los conservados
		List<ReservaDto> mostradas = !vigentes.isEmpty() ? vigentes : terminado ? ultimasReservas(reservas) : List.<ReservaDto>of();
		if (evento.getEstado() == EstadoEvento.CANCELADO && !vigentes.isEmpty()) {
			List<ReservaDto> ultimas = ultimasReservas(reservas);
			mostradas = reservas.stream()
					.filter(r -> vigentes.contains(r) || ultimas.contains(r))
					.collect(Collectors.toList());
		}
		List<ReservaDto> dias = mostradas.stream()
				.filter(r -> r.getFecha() != null)
				.sorted(Comparator.comparing(ReservaDto::getFecha))
				.collect(Collectors.toList());
		if (!dias.isEmpty()) {
			ReservaDto primera = dias.get(0);
			// Evento registrado sin lugar al que le apartaron uno en la Agenda (Nueva reserva de David): se muestra el
			// espacio de su reserva y si es al aire libre (lo necesita Clima). Solo se lee; no se guarda en el evento
			if (evento.getEspacio() == null && primera.getEspacioId() != null) {
				evento.setEspacio(primera.getEspacioId());
				try {
					EspacioDto espacio = espacioClient.getEspacioById(primera.getEspacioId());
					evento.setEspacioNombre(espacio.getNombre());
					evento.setEsAlAireLibre(Boolean.TRUE.equals(espacio.getEsAlAireLibre()));
				} catch (RuntimeException e) {
					// ms-espacios no responde: queda solo el id
				}
			}
			evento.setFecha(primera.getFecha());
			evento.setFechaFin(dias.get(dias.size() - 1).getFecha());
			evento.setHoraInicio(hhmm(primera.getHoraInicio()));
			evento.setHoraFin(hhmm(primera.getHoraFin()));
		}
	}

	// Un evento vigente (no cancelado ni finalizado) cuyas reservas vigentes ya terminaron todas pasa a FINALIZADO
	// y se guarda. Las reservas se quedan como estan en la agenda (son el historial de cuando se realizo)
	private void finalizarSiYaTermino(EventoDto evento, List<ReservaDto> vigentes) {
		if (evento.getEstado() == EstadoEvento.CANCELADO || evento.getEstado() == EstadoEvento.FINALIZADO
				|| vigentes.isEmpty()) {
			return;
		}
		LocalDateTime ahora = LocalDateTime.now(ZONA);
		for (ReservaDto reserva : vigentes) {
			LocalDateTime fin = finDe(reserva);
			if (fin == null || fin.isAfter(ahora)) {
				return;
			}
		}
		eventoRepository.findById(evento.getId()).ifPresent(guardado -> {
			guardado.setEstado(EstadoEvento.FINALIZADO);
			eventoRepository.save(guardado);
		});
		evento.setEstado(EstadoEvento.FINALIZADO);
	}

	// La ultima reserva (la de id mayor) y las de su mismo espacio y horario (los dias de un evento de varios dias)
	private List<ReservaDto> ultimasReservas(List<ReservaDto> reservas) {
		ReservaDto ultima = reservas.stream().filter(r -> r.getId() != null)
				.max(Comparator.comparing(ReservaDto::getId)).orElse(null);
		if (ultima == null) {
			return reservas;
		}
		return reservas.stream()
				.filter(r -> Objects.equals(r.getEspacioId(), ultima.getEspacioId())
						&& Objects.equals(hhmm(r.getHoraInicio()), hhmm(ultima.getHoraInicio()))
						&& Objects.equals(hhmm(r.getHoraFin()), hhmm(ultima.getHoraFin())))
				.collect(Collectors.toList());
	}

	// Las reservas del evento en ms-agenda (lista vacia si no tiene)
	private List<ReservaDto> reservasDe(Long eventoId) {
		try {
			return agendaClient.getReservasPorEvento(eventoId);
		} catch (FeignException.NotFound e) {
			return List.of();
		}
	}

	// La agenda puede devolver 10:00:00 y se muestra como 10:00
	private String hhmm(String hora) {
		return hora != null && hora.length() > 5 ? hora.substring(0, 5) : hora;
	}

	// 400, 401, 403, 404 y 409 son respuestas claras de la agenda; lo demas es que no responde
	private boolean agendaNoResponde(FeignException e) {
		return e.status() != 400 && e.status() != 401 && e.status() != 403
				&& e.status() != 404 && e.status() != 409;
	}

	// Un evento solo se finaliza si ya empezo; si no tiene reserva vigente no hay con que comparar
	private void validarYaEmpezo(Evento evento) {
		List<ReservaDto> reservas;
		try {
			reservas = reservasDe(evento.getId());
		} catch (FeignException e) {
			if (eventosConfig.isModoIndependiente() && agendaNoResponde(e)) {
				return;
			}
			throw errorDeAgenda(e);
		}
		LocalDateTime inicio = reservas.stream()
				.filter(r -> !"LIBERADA".equals(r.getEstado()))
				.map(this::inicioDe)
				.filter(i -> i != null)
				.min(LocalDateTime::compareTo)
				.orElse(null);
		if (inicio != null && LocalDateTime.now(ZONA).isBefore(inicio)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El evento aun no empieza (inicia el " + inicio.toLocalDate() + " a las " + inicio.toLocalTime()
							+ "): no se puede finalizar");
		}
	}

	// Un evento no se cancela si su ultima reserva vigente ya termino; sin reserva vigente no hay con que comparar
	private void validarNoTermino(Evento evento) {
		List<ReservaDto> reservas;
		try {
			reservas = reservasDe(evento.getId());
		} catch (FeignException e) {
			if (eventosConfig.isModoIndependiente() && agendaNoResponde(e)) {
				return;
			}
			throw errorDeAgenda(e);
		}
		LocalDateTime fin = reservas.stream()
				.filter(r -> !"LIBERADA".equals(r.getEstado()))
				.map(this::finDe)
				.filter(f -> f != null)
				.max(LocalDateTime::compareTo)
				.orElse(null);
		if (fin != null && !LocalDateTime.now(ZONA).isBefore(fin)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El evento ya termino (el " + fin.toLocalDate() + " a las " + fin.toLocalTime()
							+ "): no se puede cancelar, solo finalizar");
		}
	}

	// Fecha y hora de fin de una reserva (null si el formato no se entiende)
	private LocalDateTime finDe(ReservaDto reserva) {
		try {
			return LocalDateTime.of(LocalDate.parse(reserva.getFecha()), LocalTime.parse(hhmm(reserva.getHoraFin())));
		} catch (RuntimeException e) {
			return null;
		}
	}

	// Fecha y hora de inicio de una reserva (null si el formato no se entiende)
	private LocalDateTime inicioDe(ReservaDto reserva) {
		try {
			return LocalDateTime.of(LocalDate.parse(reserva.getFecha()), LocalTime.parse(hhmm(reserva.getHoraInicio())));
		} catch (RuntimeException e) {
			return null;
		}
	}

	// Reglas del cambio de estado (flujo del clima del PDF):
	// - no se vuelve a PROGRAMADO
	// - EN_RIESGO en cualquier evento, al aire libre o techado (1 dic 2026; antes solo al aire libre)
	// - MANTENIDO solo desde EN_RIESGO
	private void validarTransicion(Evento evento, EstadoEvento nuevo) {
		if (nuevo == EstadoEvento.PROGRAMADO) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Un evento no puede volver al estado PROGRAMADO");
		}
		// (1 dic 2026) El aviso de riesgo por clima llega a todos los eventos, tambien a los de un espacio techado
		// if (nuevo == EstadoEvento.EN_RIESGO && !Boolean.TRUE.equals(esAlAireLibreReal(evento))) {
		//	throw new ResponseStatusException(HttpStatus.CONFLICT,
		//			"Solo un evento al aire libre puede pasar a EN_RIESGO");
		// }
		if (nuevo == EstadoEvento.MANTENIDO && evento.getEstado() != EstadoEvento.EN_RIESGO) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Un evento solo puede pasar a MANTENIDO cuando esta EN_RIESGO (estado actual: " + evento.getEstado() + ")");
		}
	}

	// Si el evento se registro sin lugar y luego le apartaron uno en la Agenda, "al aire libre" sale del espacio
	// de su reserva; si tiene lugar propio, el guardado (se usa al reprogramar)
	private Boolean esAlAireLibreReal(Evento evento) {
		if (evento.getEspacio() != null) {
			return evento.getEsAlAireLibre();
		}
		return conHorario(EventoMapper.mapToEventoDto(evento)).getEsAlAireLibre();
	}

	private void validarRegistro(EventoRegistroDto dto) {
		if (dto.getTitulo() == null || dto.getTitulo().isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El titulo del evento es obligatorio");
		}
		validarTextos(dto.getTitulo(), dto.getDescripcion());
		// (22 nov 2026) Un evento se puede registrar antes de saber donde y cuando (por ejemplo, Direccion ya planea un
		// torneo pero aun no tiene lugar ni fecha): el espacio (lugar previsto), la fecha y el horario son opcionales.
		// La fecha y el horario se apartan despues en la Agenda (Nueva reserva de David)
		// if (dto.getCategoria() == null || dto.getEspacio() == null || dto.getOrganizador() == null) {
		//	throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
		//			"La categoria, el espacio y el organizador son obligatorios");
		// }
		if (dto.getCategoria() == null || dto.getOrganizador() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La categoria y el organizador son obligatorios");
		}
		if (dto.getCupoMaximo() == null || dto.getCupoMaximo() <= 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El cupo maximo debe ser mayor que 0");
		}
		// (23 nov 2026) Reparto con David: Eventos solo registra los datos del evento; el lugar, la fecha y el horario
		// los aparta ms-agenda (POST /api/v1/reservas con el eventoId). Ya no se aceptan aqui para no duplicar su funcion.
		// "Al aire libre" tambien sale del lugar apartado, asi que el del cuerpo se ignora
		if (dto.getEspacio() != null || dto.getFecha() != null || dto.getFechaFin() != null
				|| dto.getHoraInicio() != null || dto.getHoraFin() != null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"El lugar, la fecha y el horario se apartan en la Agenda (ms-agenda), no al registrar el evento");
		}
		dto.setEsAlAireLibre(Boolean.FALSE);
		// Lo de abajo ya no se usa desde el 23 nov (el registro nunca trae fecha); se conserva como estaba
		// Sin fecha ni horario: solo se registra el evento (sin reserva)
		if (dto.getFecha() == null && dto.getHoraInicio() == null && dto.getHoraFin() == null && dto.getFechaFin() == null) {
			if (dto.getEsAlAireLibre() == null) {
				dto.setEsAlAireLibre(Boolean.FALSE);
			}
			return;
		}
		// Si se manda la fecha (registro con reserva, contrato v1), van completos fecha, horario y espacio
		if (dto.getFecha() == null || dto.getHoraInicio() == null || dto.getHoraFin() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"La fecha, la hora de inicio y la hora de fin son obligatorias");
		}
		if (dto.getEspacio() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Para apartar fecha y horario hace falta el espacio");
		}
		if (!dto.getHoraFin().isAfter(dto.getHoraInicio())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"La hora de fin debe ser mayor que la hora de inicio");
		}
		validarHorario(dto.getHoraInicio(), dto.getHoraFin());
		// Antes solo lo revisaba ms-agenda; aqui tambien, para que no pase en modo independiente
		validarFechaNoPasada(dto.getFecha());
		// Evento de varios dias: fechaFin no puede ir antes de fecha y el evento dura como maximo 31 dias
		// (la misma regla que /varios-dias de ms-agenda)
		if (dto.getFechaFin() != null) {
			if (dto.getFechaFin().isBefore(dto.getFecha())) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"La fecha de fin no puede ser anterior a la fecha de inicio");
			}
			if (ChronoUnit.DAYS.between(dto.getFecha(), dto.getFechaFin()) + 1 > DIAS_MAXIMOS) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"Un evento puede durar como maximo " + DIAS_MAXIMOS + " dias");
			}
		}
		if (dto.getEsAlAireLibre() == null) {
			dto.setEsAlAireLibre(Boolean.FALSE);
		}
	}

	// Titulo: de 3 a 100 caracteres con al menos una letra; descripcion: hasta 255 (la columna de la base admite 255).
	// Mismos signos permitidos que las descripciones de ms-categorias. Antes no habia limite y un texto largo daba error 500
	private void validarTextos(String titulo, String descripcion) {
		String t = titulo.trim();
		if (t.length() < TITULO_MINIMO || t.length() > TITULO_MAXIMO) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"El titulo debe tener de " + TITULO_MINIMO + " a " + TITULO_MAXIMO + " caracteres");
		}
		if (t.codePoints().noneMatch(Character::isLetter)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El titulo debe incluir al menos una letra");
		}
		if (!TEXTO_VALIDO.matcher(t).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El titulo contiene caracteres no permitidos");
		}
		if (descripcion != null && descripcion.length() > DESCRIPCION_MAXIMA) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"La descripcion no debe exceder " + DESCRIPCION_MAXIMA + " caracteres");
		}
		if (descripcion != null && !TEXTO_VALIDO.matcher(descripcion).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La descripcion contiene caracteres no permitidos");
		}
	}

	// Un evento es de varios dias si trae fechaFin y es distinta de fecha
	private boolean esDeVariosDias(EventoRegistroDto dto) {
		return dto.getFechaFin() != null && !dto.getFechaFin().equals(dto.getFecha());
	}

	// La fecha del evento no puede ser anterior a hoy (hora de Mexico)
	// El evento debe empezar y terminar dentro del horario institucional (07:00 a 21:00).
	// Cambiar de ubicacion no lo revisa porque conserva la fecha y el horario que ya tenia
	private void validarHorario(LocalTime horaInicio, LocalTime horaFin) {
		if (horaInicio.isBefore(HORA_APERTURA) || horaFin.isAfter(HORA_CIERRE)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"El horario debe estar entre " + HORA_APERTURA + " y " + HORA_CIERRE);
		}
	}

	private void validarFechaNoPasada(LocalDate fecha) {
		if (fecha.isBefore(LocalDate.now(ZONA))) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha no puede estar en el pasado");
		}
	}

	// Para hoy, la hora de inicio debe ser despues de la hora actual (hora de Mexico)
	private void validarHoraNoPasada(LocalDate fecha, LocalTime horaInicio) {
		LocalDateTime ahora = LocalDateTime.now(ZONA);
		if (fecha.equals(ahora.toLocalDate()) && !horaInicio.isAfter(ahora.toLocalTime())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"La hora de inicio ya paso: para hoy elige una hora despues de las " + ahora.format(FORMATO_HORA));
		}
	}

	// 409 si todas las reservas ya terminaron (el evento ya se realizo). queNoSePuede completa el mensaje
	private void validarNoHaTerminado(List<ReservaDto> reservas, String queNoSePuede) {
		LocalDateTime fin = reservas.stream()
				.map(this::finDe)
				.filter(f -> f != null)
				.max(LocalDateTime::compareTo)
				.orElse(null);
		if (fin != null && !LocalDateTime.now(ZONA).isBefore(fin)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El evento ya termino (el " + fin.toLocalDate() + " a las " + fin.toLocalTime() + "): " + queNoSePuede);
		}
	}

	private void validarOrganizador(Long organizadorId) {
		UsuarioDto usuario = obtenerUsuario(organizadorId);
		if (usuario == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					"El organizador no existe con el ID: " + organizadorId);
		}
		if (!"ACTIVO".equals(usuario.getEstado())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El organizador no esta activo con el ID: " + organizadorId);
		}
		// Solo un ORGANIZADOR o un ADMINISTRADOR puede registrar eventos
		if (!"ORGANIZADOR".equals(usuario.getTipoUsuario()) && !"ADMINISTRADOR".equals(usuario.getTipoUsuario())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El usuario con el ID " + organizadorId + " no es organizador (tipo: " + usuario.getTipoUsuario() + ")");
		}
	}

	// Busca al usuario en la base de David (modo usuarios-desde-bd) o en ms-usuarios por Feign.
	// Devuelve null si no existe; 503 si la base o el servicio no responden
	private UsuarioDto obtenerUsuario(Long id) {
		// Antes, con eventos.usuarios-desde-bd=true, se leia la base de David (lo prohibe la regla 4 del PDF):
		// if (eventosConfig.isUsuariosDesdeBd()) {
		//	try {
		//		return usuarioRepository.findById(id).orElse(null);
		//	} catch (DataAccessException e) {
		//		throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
		//				"La base de datos de usuarios no esta disponible");
		//	}
		// }
		try {
			return usuarioClient.getUsuarioById(id);
		} catch (FeignException.NotFound e) {
			return null;
		// } catch (FeignException e) {
		// 	throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
		// 			"El servicio de usuarios no esta disponible");
		// }
		// (23 nov 2026) Antes todo error que no fuera 404 salia como 503 "no esta disponible" y escondia la causa
		// (por ejemplo, el 403 DOS_PASOS_REQUERIDO de David). Ahora 401 y 403 se conservan con el mensaje de ms-usuarios
		} catch (FeignException.Unauthorized e) {
			String mensaje = mensajeDe(e);
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
					"ms-usuarios rechazo el token: " + (mensaje != null ? mensaje : "vencido, invalido o sesion cerrada"));
		} catch (FeignException.Forbidden e) {
			String mensaje = mensajeDe(e);
			throw new ResponseStatusException(HttpStatus.FORBIDDEN,
					"ms-usuarios no permitio consultar al organizador: " + (mensaje != null ? mensaje : "tu rol no tiene acceso"));
		} catch (FeignException e) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
					"El servicio de usuarios no esta disponible");
		}
	}

	private void validarCategoria(Long categoriaId) {
		CategoriaDto categoria = consultar(() -> categoriaClient.getCategoriaById(categoriaId),
				"La categoria no existe con el ID: " + categoriaId, "categorias");
		// Una categoria dada de baja (estatus 0) se trata como inexistente
		if (!Integer.valueOf(1).equals(categoria.getEstatus())) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					"La categoria no existe con el ID: " + categoriaId);
		}
	}

	// Si esAlAireLibre es null no se compara con el del espacio
	private EspacioDto validarEspacio(Long espacioId, Integer cupoMaximo, Boolean esAlAireLibre, boolean exigirDisponible) {
		EspacioDto espacio = consultar(() -> espacioClient.getEspacioById(espacioId),
				"El espacio no existe con el ID: " + espacioId, "espacios");
		if (!Integer.valueOf(1).equals(espacio.getEstatus())) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El espacio no existe con el ID: " + espacioId);
		}
		if (exigirDisponible && !"DISPONIBLE".equals(espacio.getEstado())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"El espacio no esta disponible (estado: " + espacio.getEstado() + ")");
		}
		if (espacio.getCapacidad() != null && cupoMaximo > espacio.getCapacidad()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"El cupo maximo excede la capacidad del espacio (" + espacio.getCapacidad() + ")");
		}
		if (esAlAireLibre != null && !esAlAireLibre.equals(espacio.getEsAlAireLibre())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"El evento y el espacio deben coincidir en esAlAireLibre");
		}
		return espacio;
	}

	// Llama a otro servicio: 404 si no existe y 503 si no responde
	private <T> T consultar(Supplier<T> llamada, String mensajeNoExiste, String servicio) {
		try {
			return llamada.get();
		} catch (FeignException.NotFound e) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, mensajeNoExiste);
		} catch (FeignException.Unauthorized e) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
					"El servicio de " + servicio + " rechazo el token (vencido o invalido)");
		} catch (FeignException.Forbidden e) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN,
					"El servicio de " + servicio + " no permite esta operacion con tu rol");
		} catch (FeignException e) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
					"El servicio de " + servicio + " no esta disponible");
		}
	}

	// Libera todas las reservas del evento con una sola llamada a la agenda
	private void liberarReservas(Long eventoId) {
		try {
			agendaClient.liberarReservasDelEvento(eventoId);
		} catch (FeignException.NotFound e) {
			return; // el evento no tenia reservas: no hay nada que liberar
		} catch (FeignException e) {
			throw errorDeAgenda(e);
		}
	}

	// Convierte el error de ms-agenda: conserva 400/401/403/404/409 con su mensaje y el resto es 503
	private ResponseStatusException errorDeAgenda(FeignException e) {
		String mensaje = mensajeDe(e);
		return switch (e.status()) {
		case 400 -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
				mensaje != null ? mensaje : "Los datos de la reserva no son validos");
		case 401 -> new ResponseStatusException(HttpStatus.UNAUTHORIZED,
				mensaje != null ? mensaje : "La agenda rechazo el token (vencido, invalido o sesion cerrada)");
		case 403 -> new ResponseStatusException(HttpStatus.FORBIDDEN,
				mensaje != null ? mensaje : "La agenda no permite esta operacion con tu rol");
		case 404 -> new ResponseStatusException(HttpStatus.NOT_FOUND,
				mensaje != null ? mensaje : "La reserva no existe en la agenda");
		case 409 -> new ResponseStatusException(HttpStatus.CONFLICT,
				mensaje != null ? mensaje : "El espacio ya esta reservado en ese horario");
		default -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
				mensaje != null ? "El servicio de agenda no esta disponible: " + mensaje
						: "El servicio de agenda no esta disponible");
		};
	}

	// Lee el campo message del error en JSON que devuelve el otro servicio
	private String mensajeDe(FeignException e) {
		String cuerpo = e.contentUTF8();
		if (cuerpo == null) {
			return null;
		}
		Matcher matcher = CAMPO_MESSAGE.matcher(cuerpo);
		return matcher.find() ? matcher.group(1) : null;
	}
}
