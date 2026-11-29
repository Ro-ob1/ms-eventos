package itch.tpw.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import itch.tpw.entity.Evento;

public interface EventoRepository extends JpaRepository<Evento, Long> {

	// Busqueda: el titulo contiene el texto, sin importar mayusculas
	List<Evento> findByTituloContainingIgnoreCase(String titulo);

	// Eventos de los espacios indicados (la busqueda por lugar)
	List<Evento> findByEspacioIn(List<Long> espacios);

}
