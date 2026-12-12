package com.inventory.repositories;

import com.inventory.models.Envio;
import com.inventory.models.EstadoEnvio;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EnvioRepository extends MongoRepository<Envio, String> {
    Optional<Envio> findByCodigoSeguimiento(String codigoSeguimiento);
    Optional<Envio> findByOrderId(Long orderId);
    List<Envio> findByEstado(EstadoEnvio estado);
}