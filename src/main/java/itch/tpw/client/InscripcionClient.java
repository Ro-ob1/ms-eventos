package itch.tpw.client;

import java.util.List;
import java.util.Map;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

// ms-inscripciones (Andrea). Sin url se busca en Eureka por su nombre.
// La ruta y los nombres de los campos se tomaron del PDF de la maestra (inscripcion: id, evento, estudiante,
// fechaInscripcion, estado) hasta que Andrea los confirme: la ruta se cambia en application.properties
// (andrea.ruta.inscritos) y la respuesta se lee como mapa para aceptar "estudiante" o "estudianteId"
@FeignClient(name = "ms-inscripciones", url = "${andrea.url.inscripciones:}")
public interface InscripcionClient {

	@GetMapping("${andrea.ruta.inscritos}")
	List<Map<String, Object>> getInscripcionesPorEvento(@PathVariable("eventoId") Long eventoId);
}
