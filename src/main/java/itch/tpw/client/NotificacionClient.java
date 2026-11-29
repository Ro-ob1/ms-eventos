package itch.tpw.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import itch.tpw.dto.NotificacionDto;

// ms-notificaciones (Jashia, documento "Services y urls"). Sin url se busca en Eureka por su nombre.
// POST /api/v1/notificaciones registra el aviso de un usuario y le manda el correo (si no se envia el correo, lo busca en ms-usuarios)
@FeignClient(name = "ms-notificaciones", url = "${jashia.url.notificaciones:}")
public interface NotificacionClient {

	@PostMapping("/api/v1/notificaciones")
	void crearNotificacion(@RequestBody NotificacionDto notificacion);
}
