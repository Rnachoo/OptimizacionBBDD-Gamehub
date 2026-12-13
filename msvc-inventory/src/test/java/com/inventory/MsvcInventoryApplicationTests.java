package com.inventory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

// Prueba de integración: levanta toda la aplicación y se conecta a MongoDB.
// Solo corre si la variable de entorno MONGODB_URI está definida; sin ella se omite
// y el resto de las pruebas no se ve afectado.
// El secreto es solo para pruebas: la aplicación ya no trae uno por defecto.
@SpringBootTest(properties = "jwt.secret=ClaveSoloParaPruebasDeAlMenos32Caracteres")
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class MsvcInventoryApplicationTests {

    @Test
    void contextLoads() {
    }

}