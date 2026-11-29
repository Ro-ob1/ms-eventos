package itch.tpw.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "evento")
public class Evento {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;
	@Column(name = "titulo")
	private String titulo;
	@Column(name = "descripcion")
	private String descripcion;
	// Id de la categoria en ms-categorias (columna simple, sin FK entre servicios)
	@Column(name = "categoria")
	private Long categoria;
	// Id del espacio en ms-espacios
	@Column(name = "espacio")
	private Long espacio;
	// Id del organizador en ms-usuarios
	@Column(name = "organizador")
	private Long organizador;
	@Column(name = "cupoMaximo")
	private Integer cupoMaximo;
	@Column(name = "esAlAireLibre")
	private Boolean esAlAireLibre;
	@Enumerated(EnumType.STRING)
	@Column(name = "estado")
	private EstadoEvento estado;
}
