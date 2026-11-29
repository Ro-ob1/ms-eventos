package itch.tpw.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import lombok.Getter;

// Valores de application.properties que usa EventoServiceImpl
@Getter
@Component
public class EventosConfig {

	// true: se puede registrar un evento aunque ms-usuarios o ms-agenda no respondan (los campos que
	// dependen de ellos quedan en null). false: los otros servicios son obligatorios
	@Value("${eventos.modo-independiente:false}")
	private boolean modoIndependiente;

	// Desactivado (22 nov 2026): leer la base de David lo prohibe la regla 4 del PDF; siempre se consulta a ms-usuarios por Feign
	// // true: el organizador se valida leyendo la base de usuarios de David (solo lectura), sin llamar a ms-usuarios.
	// @Value("${eventos.usuarios-desde-bd:false}")
	// private boolean usuariosDesdeBd;

	// true: al cancelar, reprogramar o cambiar de lugar se avisa a los inscritos (Escenario 4 del PDF)
	@Value("${eventos.notificar-inscritos:true}")
	private boolean notificarInscritos;
}
