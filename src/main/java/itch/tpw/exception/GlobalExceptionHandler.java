package itch.tpw.exception;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import itch.tpw.dto.ErrorRespuestaDto;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.exc.MismatchedInputException;

// Convierte todas las excepciones al formato de error del contrato de David:
// { timestamp, status, error, message, path, detalles }
@RestControllerAdvice
public class GlobalExceptionHandler {

	// Los ResponseStatusException del service (404, 409, 400...) conservan su mensaje
	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ErrorRespuestaDto> handleResponseStatus(
			ResponseStatusException ex, HttpServletRequest request) {
		HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
		return construir(status, ex.getReason(), request);
	}

	// JSON mal formado, o un valor que no existe en un enum (por ejemplo un tipo invalido)
	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ErrorRespuestaDto> handleNoLegible(
			HttpMessageNotReadableException ex, HttpServletRequest request) {
		// (25 nov 2026) Una fecha u hora que no se entiende (2026-13-45, 15/12/2026, 25:00) dice que formato se espera
		for (Throwable c = ex.getCause(); c != null; c = c.getCause()) {
			if (c instanceof MismatchedInputException m && m.getTargetType() != null) {
				if (m.getTargetType() == LocalDate.class) {
					return construir(HttpStatus.BAD_REQUEST,
							"La fecha debe ser una fecha real con el formato AAAA-MM-DD (por ejemplo 2026-12-15)", request);
				}
				if (m.getTargetType() == LocalTime.class) {
					return construir(HttpStatus.BAD_REQUEST,
							"La hora debe ser una hora real con el formato HH:mm (por ejemplo 14:30)", request);
				}
			}
		}
		return construir(HttpStatus.BAD_REQUEST,
				"El cuerpo de la peticion no es valido, revise el formato y los valores permitidos", request);
	}

	// Un id que no es numero, por ejemplo /api/v1/categorias/abc
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<ErrorRespuestaDto> handleTipoArgumento(
			MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
		return construir(HttpStatus.BAD_REQUEST, "El valor del parametro no es valido: " + ex.getName(), request);
	}

	// Spring rechaza el archivo antes de llegar al controller si pasa del limite de application.properties
	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<ErrorRespuestaDto> handleArchivoGrande(
			MaxUploadSizeExceededException ex, HttpServletRequest request) {
		return construir(HttpStatus.BAD_REQUEST, "La imagen no debe exceder 2MB", request);
	}

	// Falta un campo de form-data (por ejemplo la foto) o un parametro obligatorio de la URL
	@ExceptionHandler(MissingServletRequestPartException.class)
	public ResponseEntity<ErrorRespuestaDto> handleFaltaCampo(
			MissingServletRequestPartException ex, HttpServletRequest request) {
		return construir(HttpStatus.BAD_REQUEST, "Falta el campo obligatorio: " + ex.getRequestPartName(), request);
	}

	@ExceptionHandler(MissingServletRequestParameterException.class)
	public ResponseEntity<ErrorRespuestaDto> handleFaltaParametro(
			MissingServletRequestParameterException ex, HttpServletRequest request) {
		return construir(HttpStatus.BAD_REQUEST, "Falta el parametro obligatorio: " + ex.getParameterName(), request);
	}

	// Content-Type que el endpoint no acepta (por ejemplo JSON en la ruta de la foto)
	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ErrorRespuestaDto> handleTipoContenido(
			HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
		return construir(HttpStatus.BAD_REQUEST, "Tipo de contenido no soportado: " + ex.getContentType(), request);
	}

	@ExceptionHandler(NoResourceFoundException.class)
	public ResponseEntity<ErrorRespuestaDto> handleRutaInexistente(
			NoResourceFoundException ex, HttpServletRequest request) {
		return construir(HttpStatus.NOT_FOUND, "La ruta no existe: " + request.getRequestURI(), request);
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	public ResponseEntity<ErrorRespuestaDto> handleMetodoNoPermitido(
			HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
		return construir(HttpStatus.METHOD_NOT_ALLOWED, "Metodo no permitido: " + ex.getMethod(), request);
	}

	// Cualquier otro error: nunca se manda el stack trace
	@ExceptionHandler(Exception.class)
	public ResponseEntity<ErrorRespuestaDto> handleGeneral(Exception ex, HttpServletRequest request) {
		return construir(HttpStatus.INTERNAL_SERVER_ERROR, "Error interno del servidor", request);
	}

	private ResponseEntity<ErrorRespuestaDto> construir(HttpStatus status, String mensaje, HttpServletRequest request) {
		String timestamp = LocalDateTime.now(ZoneId.of("America/Mexico_City"))
				.truncatedTo(ChronoUnit.SECONDS).toString();
		ErrorRespuestaDto cuerpo = new ErrorRespuestaDto(
				timestamp, status.value(), codigoError(status), mensaje, request.getRequestURI(), List.of());
		return ResponseEntity.status(status).body(cuerpo);
	}

	// Valores del campo "error" definidos en el contrato de David
	private String codigoError(HttpStatus status) {
		return switch (status) {
		case BAD_REQUEST -> "VALIDACION";
		case UNAUTHORIZED -> "NO_AUTENTICADO";
		case FORBIDDEN -> "SIN_PERMISO";
		case NOT_FOUND -> "NO_ENCONTRADO";
		case CONFLICT -> "CONFLICTO";
		case SERVICE_UNAVAILABLE -> "SERVICIO_NO_DISPONIBLE";
		case METHOD_NOT_ALLOWED -> "METODO_NO_PERMITIDO";
		default -> "ERROR_INTERNO";
		};
	}
}
