package itch.tpw.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import itch.tpw.dto.CategoriaDto;

@FeignClient(name = "ms-categorias")
public interface CategoriaClient {

	@GetMapping("/api/v1/categorias/{id}")
	CategoriaDto getCategoriaById(@PathVariable("id") Long id);
}
