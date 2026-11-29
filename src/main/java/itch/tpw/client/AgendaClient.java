package itch.tpw.client;

import java.util.List;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import itch.tpw.dto.ReservaCrearDto;
import itch.tpw.dto.ReservaDto;
import itch.tpw.dto.ReservaVariosDiasDto;

// url fija a la maquina de David (propiedad david.url.agenda); con url, Feign ya no busca en Eureka
@FeignClient(name = "ms-agenda", url = "${david.url.agenda}")
public interface AgendaClient {

	@PostMapping("/api/v1/reservas")
	ReservaDto crearReserva(@RequestBody ReservaCrearDto reserva);

	// Evento de varios dias: una reserva por dia; si un solo dia choca responde 409 y no guarda ninguna
	@PostMapping("/api/v1/reservas/varios-dias")
	List<ReservaDto> crearReservasVariosDias(@RequestBody ReservaVariosDiasDto reserva);

	@GetMapping("/api/v1/reservas/evento/{eventoId}")
	List<ReservaDto> getReservasPorEvento(@PathVariable("eventoId") Long eventoId);

	@PatchMapping("/api/v1/reservas/{id}/liberar")
	ReservaDto liberarReserva(@PathVariable("id") Long id);

	// Reprogramar o cambiar de espacio una reserva
	@PutMapping("/api/v1/reservas/{id}")
	ReservaDto actualizarReserva(@PathVariable("id") Long id, @RequestBody ReservaCrearDto reserva);

	// Libera todas las reservas del evento
	@PatchMapping("/api/v1/reservas/evento/{eventoId}/liberar")
	List<ReservaDto> liberarReservasDelEvento(@PathVariable("eventoId") Long eventoId);
}
