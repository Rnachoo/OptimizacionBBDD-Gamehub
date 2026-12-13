package com.gamehub.ordenes;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@OpenAPIDefinition(info = @Info(
        title = "GameHub API - Órdenes y Checkout",
        version = "0.1",
        description = "Órdenes en Oracle y checkout integrado con Inventario y Pagos."
))
public class MsvcOrdenesApplication {

    public static void main(String[] args) {
        SpringApplication.run(MsvcOrdenesApplication.class, args);
    }
}
