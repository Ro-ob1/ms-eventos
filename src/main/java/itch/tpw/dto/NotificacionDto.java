package itch.tpw.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Lo que se manda a ms-notificaciones (campos de Notificacion.java de Jashia)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class NotificacionDto {

	private Long usuarioId;
	private String titulo;
	private String mensaje;
	// EMAIL, SISTEMA o INSCRIPCION; con EMAIL ademas se manda el correo
	private String tipoNotificacion;
	private Long eventoId;
}
