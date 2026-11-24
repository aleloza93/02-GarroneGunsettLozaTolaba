package com.tuti.daos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

import com.tuti.daos.entities.Pago;

public interface PagoRepository extends JpaRepository<Pago, Long> {
    // Spring arma las consultas con estos nombres. Factura_Id apunta al ID de la relacion.
    boolean existsByFactura_Id(Long facturaId);
    // Optional porque una factura puede no tener pago; la base admite como maximo uno.
    Optional<Pago> findByFactura_Id(Long facturaId);
    // Ordenamos por ID para que el listado salga siempre en el mismo orden.
    List<Pago> findAllByOrderByIdAsc();
}
