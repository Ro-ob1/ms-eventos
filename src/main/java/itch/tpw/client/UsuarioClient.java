package itch.tpw.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import itch.tpw.dto.UsuarioDto;

// El name debe coincidir con el spring.application.name de ms-usuarios en Eureka
// url fija a la maquina de David (propiedad david.url.usuarios); con url, Feign ya no busca en Eureka
@FeignClient(name = "ms-usuarios", url = "${david.url.usuarios}")
public interface UsuarioClient {

	@GetMapping("/api/v1/usuarios/{id}")
	UsuarioDto getUsuarioById(@PathVariable("id") Long id);
}
