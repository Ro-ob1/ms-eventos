package itch.tpw.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Cuerpo de todos los errores, con el mismo formato del contrato de David
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ErrorRespuestaDto {

	private String timestamp;
	private Integer status;
	private String error;
	private String message;
	private String path;
	private List<String> detalles;
}
