package itch.tpw.client;

import java.util.List;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import itch.tpw.dto.EspacioDto;

@FeignClient(name = "ms-espacios")
public interface EspacioClient {

	@GetMapping("/api/v1/espacios/{id}")
	EspacioDto getEspacioById(@PathVariable("id") Long id);

	// Espacios activos cuyo nombre contiene el texto
	@GetMapping("/api/v1/espacios/buscar/{nombre}")
	List<EspacioDto> buscarEspaciosPorNombre(@PathVariable("nombre") String nombre);
}
